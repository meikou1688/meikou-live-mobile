// netem：單向／雙向 UDP 網路模擬（延遲、抖動、掉包、連續掉包、頻寬上限、MTU 分片掉包）
package main

import (
	"flag"
	"fmt"
	"math/rand"
	"net"
	"os"
	"sync"
	"sync/atomic"
	"time"
)

var (
	listen  = flag.String("listen", "127.0.0.1:9200", "")
	target  = flag.String("to", "127.0.0.1:9201", "")
	loss    = flag.Float64("loss", 0, "uplink loss per IP packet (fraction)")
	dloss   = flag.Float64("dloss", 0, "downlink loss")
	delay   = flag.Duration("delay", 0, "one-way delay each direction")
	jitter  = flag.Duration("jitter", 0, "uniform extra delay 0..jitter (uplink, may reorder)")
	rate    = flag.Int("kbps", 0, "uplink rate limit (0=none)")
	queue   = flag.Duration("queue", 200*time.Millisecond, "uplink queue before tail drop")
	mtu     = flag.Int("mtu", 0, "tunnel MTU: bigger IP packets split into fragments, each lost independently")
	burst   = flag.Float64("burst", 0, "prob. per packet of entering a loss burst")
	burstLn = flag.Int("burstlen", 0, "packets lost per burst")
	bigloss = flag.Float64("bigloss", 1, "loss prob. for packets over -bigdrop")
	bigdrop = flag.Int("bigdrop", 0, "drop every IP packet (incl. retransmits) bigger than this many bytes: path MTU black hole")
	blackAt = flag.Duration("blackat", 0, "start of a total outage (both directions), counted from the first packet")
	blackLn = flag.Duration("blackfor", 0, "how long the total outage lasts")
)

var firstPacket atomic.Int64

// blackout：現在是不是完全斷訊（進隧道、換基地台）
func blackout() bool {
	t0 := firstPacket.Load()
	if *blackLn == 0 || t0 == 0 {
		return false
	}
	d := time.Since(time.Unix(0, t0))
	return d >= *blackAt && d < *blackAt+*blackLn
}

type item struct {
	b  []byte
	at time.Time
}

func main() {
	flag.Parse()
	la, _ := net.ResolveUDPAddr("udp", *listen)
	ta, _ := net.ResolveUDPAddr("udp", *target)
	in, err := net.ListenUDP("udp", la)
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
	out, err := net.DialUDP("udp", nil, ta)
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
	var client atomic.Pointer[net.UDPAddr]
	var maxSz atomic.Int64
	var upPk, upLost, upQ, frags, dnPk, dnLost atomic.Int64
	var mu sync.Mutex
	nextFree := time.Now()
	burstLeft := 0
	go func() {
		for range time.Tick(5 * time.Second) {
			fmt.Fprintf(os.Stderr, "netem max=%d up=%d lost=%d qdrop=%d fragpk=%d down=%d dlost=%d\n", maxSz.Load(), upPk.Load(), upLost.Load(), upQ.Load(), frags.Load(), dnPk.Load(), dnLost.Load())
		}
	}()
	type job struct {
		c  *net.UDPConn
		to *net.UDPAddr
		b  []byte
		at time.Time
	}
	upq := make(chan job, 100000)
	dnq := make(chan job, 100000)
	run := func(q chan job) {
		for j := range q {
			if d := time.Until(j.at); d > 0 {
				time.Sleep(d)
			}
			if j.to == nil {
				j.c.Write(j.b)
			} else {
				j.c.WriteToUDP(j.b, j.to)
			}
		}
	}
	go run(upq)
	go run(dnq)
	// 依序送出（真實網路大多不會亂序）；-jitter 才用計時器，會亂序
	sendLater := func(c *net.UDPConn, to *net.UDPAddr, b []byte, at time.Time) {
		if *jitter > 0 && to == nil {
			time.AfterFunc(time.Until(at), func() { c.Write(b) })
			return
		}
		if to == nil {
			upq <- job{c, to, b, at}
		} else {
			dnq <- job{c, to, b, at}
		}
	}
	// downlink: studio -> phone
	go func() {
		buf := make([]byte, 65536)
		for {
			n, err := out.Read(buf)
			if err != nil {
				continue // 接收端還沒開始聽時會收到「連線被拒」，之後會再開
			}
			dnPk.Add(1)
			if blackout() {
				dnLost.Add(1)
				continue
			}
			if rand.Float64() < *dloss {
				dnLost.Add(1)
				continue
			}
			if c := client.Load(); c != nil {
				sendLater(in, c, append([]byte(nil), buf[:n]...), time.Now().Add(*delay))
			}
		}
	}()
	buf := make([]byte, 65536)
	for {
		n, from, err := in.ReadFromUDP(buf)
		if err != nil {
			return
		}
		client.Store(from)
		firstPacket.CompareAndSwap(0, time.Now().UnixNano())
		upPk.Add(1)
		if blackout() {
			upLost.Add(1)
			continue
		}
		if int64(n) > maxSz.Load() {
			maxSz.Store(int64(n))
		}
		b := append([]byte(nil), buf[:n]...)
		ipLen := n + 28
		nfrag := 1
		if *mtu > 0 && ipLen > *mtu {
			per := (*mtu - 20) &^ 7
			nfrag = (n + 8 + per - 1) / per
			frags.Add(1)
		}
		lost := *bigdrop > 0 && ipLen > *bigdrop && rand.Float64() < *bigloss
		mu.Lock()
		for f := 0; f < nfrag; f++ {
			if burstLeft > 0 {
				burstLeft--
				lost = true
			} else if *burst > 0 && rand.Float64() < *burst {
				burstLeft = *burstLn - 1
				lost = true
			} else if rand.Float64() < *loss {
				lost = true
			}
		}
		now := time.Now()
		at := now
		if *rate > 0 {
			if nextFree.Before(now) {
				nextFree = now
			}
			if nextFree.Sub(now) > *queue {
				upQ.Add(1)
				mu.Unlock()
				continue
			}
			nextFree = nextFree.Add(time.Duration(int64(ipLen+nfrag*28) * 8 * int64(time.Second) / int64(*rate*1000)))
			at = nextFree
		}
		mu.Unlock()
		if lost {
			upLost.Add(1)
			continue
		}
		at = at.Add(*delay)
		if *jitter > 0 {
			at = at.Add(time.Duration(rand.Int63n(int64(*jitter))))
		}
		sendLater(out, nil, b, at)
	}
}
