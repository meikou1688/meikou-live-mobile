package tailnet

import (
	"context"
	"net"
	"strconv"
	"sync/atomic"
	"testing"
	"time"

	"tailscale.com/ipn/store/mem"
	"tailscale.com/tsnet"
	"tailscale.com/types/logger"
)

// SRT 送關鍵畫格時會一口氣送出上百個 1332 位元組的封包，轉送時不能掉
func TestUDPBurst(t *testing.T) {
	ctx, cancel := context.WithTimeout(context.Background(), 90*time.Second)
	defer cancel()
	controlURL := startControl(t, false)
	studio := &tsnet.Server{Dir: t.TempDir(), ControlURL: controlURL, Hostname: "studio", Store: new(mem.Store), Ephemeral: true, Logf: logger.Discard}
	defer studio.Close()
	st, err := studio.Up(ctx)
	if err != nil {
		t.Fatal(err)
	}
	sip := st.TailscaleIPs[0]
	pc, err := studio.ListenPacket("udp", net.JoinHostPort(sip.String(), "9001"))
	if err != nil {
		t.Fatal(err)
	}
	var got atomic.Int64
	go func() {
		b := make([]byte, 2048)
		for {
			n, a, err := pc.ReadFrom(b)
			if err != nil {
				return
			}
			if n == 3 {
				_, _ = pc.WriteTo(b[:n], a)
				continue
			}
			got.Add(1)
		}
	}()
	testHook = func(s *tsnet.Server) { s.Store = new(mem.Store); s.Ephemeral = true }
	defer func() { testHook = nil }()
	if err := Start(t.TempDir(), "phone", controlURL, ""); err != nil {
		t.Fatal(err)
	}
	defer Stop()
	waitState(t, "Running", 30*time.Second)
	up, err := ForwardUDP(net.JoinHostPort(sip.String(), "9001"))
	if err != nil {
		t.Fatal(err)
	}
	u, err := net.Dial("udp", "127.0.0.1:"+strconv.FormatInt(up, 10))
	if err != nil {
		t.Fatal(err)
	}
	defer u.Close()
	ok := false
	for i := 0; i < 30 && !ok; i++ {
		_, _ = u.Write([]byte("srt"))
		_ = u.SetReadDeadline(time.Now().Add(time.Second))
		b := make([]byte, 16)
		n, err := u.Read(b)
		ok = err == nil && n == 3
	}
	if !ok {
		t.Fatal("UDP 不通")
	}
	pkt := make([]byte, 1332)
	const bursts, per = 10, 300
	for i := 0; i < bursts; i++ {
		for j := 0; j < per; j++ {
			_, _ = u.Write(pkt)
		}
		time.Sleep(200 * time.Millisecond)
	}
	time.Sleep(2 * time.Second)
	t.Logf("送出 %d，收到 %d", bursts*per, got.Load())
	if got.Load() < bursts*per*99/100 {
		t.Fatalf("掉封包：送出 %d，只收到 %d", bursts*per, got.Load())
	}
}
