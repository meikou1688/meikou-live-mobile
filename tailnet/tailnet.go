// Package tailnet 是 Meikou Live Mobile 內建的 Tailscale（Tailscale 官方 tsnet，BSD-3-Clause）。
//
// 用 gomobile bind 編成 Android 的 .aar（Java 類別 tailnet.Tailnet）。
// 網路堆疊在 APP 裡、使用者空間執行：不用安裝 Tailscale App、不需要 VPN 權限，
// 只有 Meikou Live Mobile 連導播機的連線走 tailnet，手機其他 APP 不受影響。
//
// 用法：Start 之後，把要連的導播機位址（100.x.y.z:埠）交給 ForwardTCP／ForwardUDP，
// 會在手機本機 127.0.0.1 開一個埠，APP 原本的 Tally（TCP）與 SRT（UDP）連這個本機埠就會走 tailnet。
package tailnet

import (
	"context"
	"errors"
	"io"
	"log"
	"net"
	"net/netip"
	"os"
	"sync"
	"time"

	_ "tailscale.com/feature/androidbin" // Android：網路介面、DNS、憑證
	"tailscale.com/ipn"
	"tailscale.com/tsnet"
)

var (
	mu       sync.Mutex
	srv      *tsnet.Server
	cancel   context.CancelFunc
	state    = "Off"
	authURL  string
	ip       string
	lastErr  string
	forwards = map[string]io.Closer{} // "tcp|100.x:47801" → 本機 listener
	ports    = map[string]int{}
)

// 只給自動測試用
var testHook func(*tsnet.Server)

// Start 加入 tailnet。dir：登入資料存放處（APP 私有資料夾）；controlURL 空白＝Tailscale 官方，
// 否則是自架 Headscale；authKey 空白＝用瀏覽器登入（看 AuthURL）。已經啟動時先停掉再啟動。
func Start(dir, hostname, controlURL, authKey string) error {
	Stop()
	if dir == "" {
		return errors.New("需要資料夾")
	}
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return err
	}
	os.Setenv("TS_NO_LOGS_NO_SUPPORT", "true") // 不上傳除錯記錄
	s := &tsnet.Server{
		Dir:        dir,
		Hostname:   hostname,
		ControlURL: controlURL,
		AuthKey:    authKey,
		Logf:       func(string, ...any) {},
		UserLogf:   log.Printf,
	}
	if testHook != nil {
		testHook(s)
	}
	ctx, c := context.WithCancel(context.Background())
	mu.Lock()
	srv, cancel = s, c
	state, authURL, ip, lastErr = "Starting", "", "", ""
	mu.Unlock()
	if err := s.Start(); err != nil {
		setErr(err.Error())
		return err
	}
	go watch(ctx, s)
	return nil
}

// Stop 離開 tailnet，關掉所有本機轉送埠（登入資料保留，下次 Start 自動連上）
func Stop() {
	mu.Lock()
	s, c := srv, cancel
	srv, cancel = nil, nil
	for k, f := range forwards {
		_ = f.Close()
		delete(forwards, k)
		delete(ports, k)
	}
	state, authURL, ip = "Off", "", ""
	mu.Unlock()
	if c != nil {
		c()
	}
	if s != nil {
		_ = s.Close()
	}
}

// Logout 登出並清除這支手機在 tailnet 的登入
func Logout() error {
	s := current()
	if s == nil {
		return errors.New("內建 Tailscale 沒有啟動")
	}
	lc, err := s.LocalClient()
	if err != nil {
		return err
	}
	ctx, c := context.WithTimeout(context.Background(), 10*time.Second)
	defer c()
	return lc.Logout(ctx)
}

// State：Off、Starting、NeedsLogin、Running、Error
func State() string { mu.Lock(); defer mu.Unlock(); return state }

// AuthURL 瀏覽器登入網址（State 是 NeedsLogin 時）
func AuthURL() string { mu.Lock(); defer mu.Unlock(); return authURL }

// IP 這支手機的 tailnet 位址
func IP() string { mu.Lock(); defer mu.Unlock(); return ip }

// LastError 最近一次錯誤
func LastError() string { mu.Lock(); defer mu.Unlock(); return lastErr }

func current() *tsnet.Server { mu.Lock(); defer mu.Unlock(); return srv }

func setErr(e string) {
	mu.Lock()
	lastErr = e
	state = "Error"
	mu.Unlock()
}

func watch(ctx context.Context, s *tsnet.Server) {
	lc, err := s.LocalClient()
	if err != nil {
		setErr(err.Error())
		return
	}
	for ctx.Err() == nil {
		w, err := lc.WatchIPNBus(ctx, ipn.NotifyInitialState)
		if err != nil {
			time.Sleep(time.Second)
			continue
		}
		asked := false
		for {
			n, err := w.Next()
			if err != nil {
				break
			}
			mu.Lock()
			if srv != s {
				mu.Unlock()
				w.Close()
				return
			}
			if n.ErrMessage != nil {
				lastErr = *n.ErrMessage
			}
			if n.BrowseToURL != nil {
				authURL = *n.BrowseToURL
			}
			if n.State != nil {
				switch *n.State {
				case ipn.Running:
					state, authURL, lastErr = "Running", "", ""
					if v4, _ := s.TailscaleIPs(); v4.IsValid() {
						ip = v4.String()
					}
				case ipn.NeedsLogin:
					state, ip = "NeedsLogin", ""
					if authURL == "" && !asked {
						asked = true
						go func() { _ = lc.StartLoginInteractive(ctx) }()
					}
				default:
					state, ip = "Starting", ""
				}
			}
			mu.Unlock()
		}
		w.Close()
	}
}

// Probe 透過 tailnet 試連導播機的 TCP 埠（例如 Tally 47801），連得上回傳 nil
func Probe(remote string, timeoutMs int64) error {
	s := current()
	if s == nil {
		return errors.New("內建 Tailscale 沒有啟動")
	}
	ctx, c := context.WithTimeout(context.Background(), time.Duration(timeoutMs)*time.Millisecond)
	defer c()
	conn, err := s.Dial(ctx, "tcp", remote)
	if err != nil {
		return err
	}
	return conn.Close()
}

// ForwardTCP 在手機 127.0.0.1 開一個 TCP 埠，連進來的連線經 tailnet 轉到 remote（例如 100.64.0.1:47801）。
// 同一個 remote 會重複使用同一個本機埠。回傳本機埠號。
func ForwardTCP(remote string) (int64, error) { return forward("tcp", remote) }

// ForwardUDP 同上，UDP（SRT 畫面走這裡）
func ForwardUDP(remote string) (int64, error) { return forward("udp", remote) }

func forward(proto, remote string) (int64, error) {
	if _, err := netip.ParseAddrPort(remote); err != nil {
		return 0, err
	}
	key := proto + "|" + remote
	mu.Lock()
	defer mu.Unlock()
	if srv == nil {
		return 0, errors.New("內建 Tailscale 沒有啟動")
	}
	if p, ok := ports[key]; ok {
		return int64(p), nil
	}
	s := srv
	switch proto {
	case "tcp":
		ln, err := net.Listen("tcp", "127.0.0.1:0")
		if err != nil {
			return 0, err
		}
		forwards[key] = ln
		ports[key] = ln.Addr().(*net.TCPAddr).Port
		go serveTCP(s, ln, remote)
	default:
		pc, err := net.ListenPacket("udp", "127.0.0.1:0")
		if err != nil {
			return 0, err
		}
		if uc, ok := pc.(*net.UDPConn); ok {
			_ = uc.SetReadBuffer(8 << 20) // 系統上限較低時會自動用上限
		}
		forwards[key] = pc
		ports[key] = pc.LocalAddr().(*net.UDPAddr).Port
		go serveUDP(s, pc, remote)
	}
	return int64(ports[key]), nil
}

func serveTCP(s *tsnet.Server, ln net.Listener, remote string) {
	for {
		c, err := ln.Accept()
		if err != nil {
			return
		}
		go func() {
			defer c.Close()
			ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
			d, err := s.Dial(ctx, "tcp", remote)
			cancel()
			if err != nil {
				return
			}
			defer d.Close()
			done := make(chan struct{}, 2)
			go func() { _, _ = io.Copy(d, c); closeWrite(d); done <- struct{}{} }()
			go func() { _, _ = io.Copy(c, d); closeWrite(c); done <- struct{}{} }()
			<-done
			<-done
		}()
	}
}

func closeWrite(c net.Conn) {
	if cw, ok := c.(interface{ CloseWrite() error }); ok {
		_ = cw.CloseWrite()
	}
}

const udpIdle = 60 * time.Second

// serveUDP：APP 每個本機 UDP 來源（SRT socket）各開一條 tailnet UDP 連線，回程原路送回。
//
// 送往 tailnet 不在讀取迴圈裡直接寫：加密送進 tailnet 比較慢，SRT 送關鍵畫格時一次上百個封包，
// 本機 socket 的緩衝會滿、封包被系統丟掉（電腦上的畫面變雪花）。所以讀到就排進佇列，由另一個 goroutine 送。
func serveUDP(s *tsnet.Server, pc net.PacketConn, remote string) {
	type session struct {
		c    net.Conn
		q    chan []byte
		done chan struct{}
	}
	var smu sync.Mutex
	sessions := map[string]*session{}
	defer func() {
		smu.Lock()
		for _, ss := range sessions {
			_ = ss.c.Close()
		}
		smu.Unlock()
	}()
	buf := make([]byte, 64*1024)
	for {
		n, from, err := pc.ReadFrom(buf)
		if err != nil {
			return
		}
		key := from.String()
		smu.Lock()
		ss := sessions[key]
		if ss == nil {
			ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
			c, err := s.Dial(ctx, "udp", remote)
			cancel()
			if err != nil {
				smu.Unlock()
				continue
			}
			ss = &session{c: c, q: make(chan []byte, udpQueueLen), done: make(chan struct{})}
			sessions[key] = ss
			// 送：佇列 → tailnet
			go func(ss *session) {
				for {
					select {
					case pkt := <-ss.q:
						_, _ = ss.c.Write(pkt)
					case <-ss.done:
						return
					}
				}
			}(ss)
			// 收：tailnet → APP
			go func(ss *session, from net.Addr, key string) {
				rb := make([]byte, 64*1024)
				for {
					_ = ss.c.SetReadDeadline(time.Now().Add(udpIdle))
					m, err := ss.c.Read(rb)
					if err != nil {
						break
					}
					if _, err := pc.WriteTo(rb[:m], from); err != nil {
						break
					}
				}
				smu.Lock()
				if sessions[key] == ss {
					delete(sessions, key)
				}
				smu.Unlock()
				close(ss.done)
				_ = ss.c.Close()
			}(ss, from, key)
		}
		smu.Unlock()
		pkt := make([]byte, n)
		copy(pkt, buf[:n])
		select {
		case ss.q <- pkt:
		default: // 佇列滿：網路真的跟不上，丟掉讓 SRT 重送（手機端會降低位元率）
		}
	}
}

// udpQueueLen：每條連線最多排隊的封包數（一個約 1.3 KB，2048 個約 2.7 MB，1080p 約 4 秒）
const udpQueueLen = 2048

// peerPath（不匯出：gomobile 不支援多個回傳值，APP 經 /path 查詢）回報到導播機（Tailscale IP）的連線方式：direct＝直接連線（addr 是對方實際位址），
// 否則經 Tailscale 中繼伺服器（relay 是中繼站代號，例如 tok、hkg）。中繼比直連慢、頻寬也比較小。
func peerPath(ip string) (direct bool, addr, relay string, err error) {
	s := current()
	if s == nil {
		return false, "", "", errors.New("內建 Tailscale 沒有啟動")
	}
	target, err := netip.ParseAddr(ip)
	if err != nil {
		return false, "", "", err
	}
	lc, err := s.LocalClient()
	if err != nil {
		return false, "", "", err
	}
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	st, err := lc.Status(ctx)
	if err != nil {
		return false, "", "", err
	}
	for _, p := range st.Peer {
		for _, a := range p.TailscaleIPs {
			if a == target {
				return p.CurAddr != "", p.CurAddr, p.Relay, nil
			}
		}
	}
	return false, "", "", errors.New("tailnet 裡找不到這台導播機")
}
