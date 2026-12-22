package tailnet

// 端對端測試：Tailscale 的測試控制伺服器＋DERP，一個 tsnet 節點當導播機（TCP／UDP echo），
// 這個套件當手機：Start → ForwardTCP／ForwardUDP → 連手機本機埠，要收到導播機的回應。

import (
	"context"
	"encoding/json"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strconv"
	"testing"
	"time"

	"tailscale.com/ipn/store/mem"
	"tailscale.com/net/netns"
	"tailscale.com/tailcfg"
	"tailscale.com/tsnet"
	"tailscale.com/tstest/integration"
	"tailscale.com/tstest/integration/testcontrol"
	"tailscale.com/types/logger"
)

func startControl(t *testing.T, requireAuth bool) string {
	netns.SetEnabled(false)
	derpMap := integration.RunDERPAndSTUN(t, logger.Discard, "127.0.0.1")
	control := &testcontrol.Server{
		DERPMap:        derpMap,
		DNSConfig:      &tailcfg.DNSConfig{Proxied: true},
		MagicDNSDomain: "tail-scale.ts.net",
		Logf:           logger.Discard,
		RequireAuth:    requireAuth,
	}
	control.HTTPTestServer = httptest.NewUnstartedServer(control)
	control.HTTPTestServer.Start()
	t.Cleanup(control.HTTPTestServer.Close)
	return control.HTTPTestServer.URL
}

func waitState(t *testing.T, want string, d time.Duration) {
	t.Helper()
	end := time.Now().Add(d)
	for time.Now().Before(end) {
		if State() == want && (want != "NeedsLogin" || AuthURL() != "") {
			return
		}
		time.Sleep(50 * time.Millisecond)
	}
	t.Fatalf("state = %s（%s），等不到 %s", State(), LastError(), want)
}

func TestForwardToStudio(t *testing.T) {
	ctx, cancel := context.WithTimeout(context.Background(), 90*time.Second)
	defer cancel()
	controlURL := startControl(t, false)

	// 導播機
	studio := &tsnet.Server{Dir: t.TempDir(), ControlURL: controlURL, Hostname: "studio", Store: new(mem.Store), Ephemeral: true, Logf: logger.Discard}
	defer studio.Close()
	st, err := studio.Up(ctx)
	if err != nil {
		t.Fatal(err)
	}
	sip := st.TailscaleIPs[0]
	ln, err := studio.Listen("tcp", ":47801")
	if err != nil {
		t.Fatal(err)
	}
	go func() {
		for {
			c, err := ln.Accept()
			if err != nil {
				return
			}
			go func() { defer c.Close(); _, _ = io.Copy(c, c) }()
		}
	}()
	pc, err := studio.ListenPacket("udp", net.JoinHostPort(sip.String(), "9001"))
	if err != nil {
		t.Fatal(err)
	}
	go func() {
		b := make([]byte, 2048)
		for {
			n, a, err := pc.ReadFrom(b)
			if err != nil {
				return
			}
			_, _ = pc.WriteTo(b[:n], a)
		}
	}()

	// 手機
	testHook = func(s *tsnet.Server) { s.Store = new(mem.Store); s.Ephemeral = true }
	defer func() { testHook = nil }()
	if err := Start(t.TempDir(), "phone", controlURL, ""); err != nil {
		t.Fatal(err)
	}
	defer Stop()
	waitState(t, "Running", 30*time.Second)
	if IP() == "" {
		t.Fatal("沒有 tailnet 位址")
	}

	remoteTCP := net.JoinHostPort(sip.String(), "47801")
	var perr error
	for i := 0; i < 50; i++ {
		if perr = Probe(remoteTCP, 2000); perr == nil {
			break
		}
		time.Sleep(200 * time.Millisecond)
	}
	if perr != nil {
		t.Fatalf("Probe: %v", perr)
	}

	tp, err := ForwardTCP(remoteTCP)
	if err != nil {
		t.Fatal(err)
	}
	if again, _ := ForwardTCP(remoteTCP); again != tp {
		t.Fatalf("同一個位址要用同一個本機埠：%d %d", tp, again)
	}
	c, err := net.Dial("tcp", "127.0.0.1:"+strconv.FormatInt(tp, 10))
	if err != nil {
		t.Fatal(err)
	}
	_ = c.SetDeadline(time.Now().Add(20 * time.Second))
	_, _ = c.Write([]byte("hello\n"))
	got := make([]byte, 6)
	if _, err := io.ReadFull(c, got); err != nil || string(got) != "hello\n" {
		t.Fatalf("TCP：%q %v", got, err)
	}
	c.Close()
	t.Log("Tally（TCP）OK")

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
	for i := 0; i < 20 && !ok; i++ {
		_, _ = u.Write([]byte("srt"))
		_ = u.SetReadDeadline(time.Now().Add(time.Second))
		b := make([]byte, 16)
		n, err := u.Read(b)
		ok = err == nil && string(b[:n]) == "srt"
	}
	if !ok {
		t.Fatal("UDP（SRT）轉送失敗")
	}
	t.Log("SRT（UDP）OK")

	// 連線方式：測試裡兩個節點在同一台機器，有通過封包後應該是直連或中繼其中一種，不能出錯
	var direct bool
	var addr, relay string
	for i := 0; i < 30; i++ {
		direct, addr, relay, err = peerPath(sip.String())
		if err == nil && (direct || relay != "") {
			break
		}
		time.Sleep(200 * time.Millisecond)
	}
	if err != nil {
		t.Fatalf("peerPath: %v", err)
	}
	t.Logf("連線方式：direct=%v addr=%s relay=%s", direct, addr, relay)
	if _, _, _, err := peerPath("100.100.100.100"); err == nil {
		t.Fatal("不在 tailnet 的位址要回報錯誤")
	}

	Stop()
	if State() != "Off" {
		t.Fatalf("Stop 之後 state = %s", State())
	}
	if _, err := ForwardTCP(remoteTCP); err == nil {
		t.Fatal("Stop 之後不能再開轉送")
	}
}

func TestBrowserLoginURL(t *testing.T) {
	controlURL := startControl(t, true)
	testHook = func(s *tsnet.Server) { s.Store = new(mem.Store); s.Ephemeral = true }
	defer func() { testHook = nil }()
	if err := Start(t.TempDir(), "phone", controlURL, ""); err != nil {
		t.Fatal(err)
	}
	defer Stop()
	waitState(t, "NeedsLogin", 30*time.Second)
	t.Logf("登入網址：%s", AuthURL())
}

// 獨立程序模式：control.json、權杖、/status、/forward
func TestServiceControl(t *testing.T) {
	controlURL := startControl(t, true)
	testHook = func(s *tsnet.Server) { s.Store = new(mem.Store); s.Ephemeral = true }
	defer func() { testHook = nil }()
	dir := t.TempDir()
	if err := RunService(dir, "phone", controlURL, ""); err != nil {
		t.Fatal(err)
	}
	defer StopService()
	b, err := os.ReadFile(filepath.Join(dir, "control.json"))
	if err != nil {
		t.Fatal(err)
	}
	var ctl struct {
		Port  int    `json:"port"`
		Token string `json:"token"`
	}
	if err := json.Unmarshal(b, &ctl); err != nil || ctl.Port == 0 || len(ctl.Token) != 32 {
		t.Fatalf("control.json：%s %v", b, err)
	}
	base := "http://127.0.0.1:" + strconv.Itoa(ctl.Port)
	// 沒有權杖要被拒絕
	if r, err := http.Get(base + "/status"); err != nil || r.StatusCode != http.StatusForbidden {
		t.Fatalf("沒有權杖也能用：%v %v", r, err)
	}
	get := func(path string) map[string]any {
		req, _ := http.NewRequest("GET", base+path, nil)
		req.Header.Set("X-Meikou-Token", ctl.Token)
		r, err := http.DefaultClient.Do(req)
		if err != nil {
			t.Fatal(err)
		}
		defer r.Body.Close()
		var m map[string]any
		_ = json.NewDecoder(r.Body).Decode(&m)
		return m
	}
	end := time.Now().Add(30 * time.Second)
	for time.Now().Before(end) {
		if m := get("/status"); m["state"] == "NeedsLogin" && m["authURL"] != "" {
			break
		}
		time.Sleep(100 * time.Millisecond)
	}
	if m := get("/status"); m["state"] != "NeedsLogin" {
		t.Fatalf("status：%v", m)
	}
	if m := get("/forward?proto=udp&remote=100.64.0.9:9001"); m["port"] == nil {
		t.Fatalf("forward：%v", m)
	}
	if _, err := os.Stat(filepath.Join(dir, "crash.txt")); err != nil {
		t.Fatalf("沒有當機記錄檔：%v", err)
	}
}
