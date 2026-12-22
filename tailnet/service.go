package tailnet

// 在 APP 的獨立程序（:tailnet）裡執行內建 Tailscale：
// 這個程序就算當掉，也不會讓 Meikou Live Mobile 本身關閉。
// 主程序透過 127.0.0.1 上的小型 HTTP 控制介面（附隨機權杖）查狀態、開轉送埠、試連。
// Go 的當機訊息寫進 dir/crash.txt，主程序可以讀出來給使用者看。

import (
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"log"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"runtime/debug"
	"strconv"
	"sync"
)

var (
	svcMu  sync.Mutex
	svcLn  net.Listener
	logOut *os.File
)

// RunService 在目前程序啟動內建 Tailscale 與控制介面，控制介面的埠號與權杖寫到 dir/control.json。
func RunService(dir, hostname, controlURL, authKey string) error {
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return err
	}
	// 當機訊息與記錄都寫到檔案（Android 的標準錯誤輸出看不到）
	if f, err := os.OpenFile(filepath.Join(dir, "crash.txt"), os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o600); err == nil {
		_ = debug.SetCrashOutput(f, debug.CrashOptions{})
		f.Close()
	}
	if f, err := os.OpenFile(filepath.Join(dir, "tailnet.log"), os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o600); err == nil {
		logOut = f
		log.SetOutput(f)
	}
	_ = os.Remove(filepath.Join(dir, "control.json"))
	log.Printf("內建 Tailscale 啟動中")

	token := make([]byte, 16)
	_, _ = rand.Read(token)
	tok := hex.EncodeToString(token)
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return err
	}
	svcMu.Lock()
	svcLn = ln
	svcMu.Unlock()
	go func() { _ = http.Serve(ln, controlHandler(tok)) }()

	if err := Start(filepath.Join(dir, "state"), hostname, controlURL, authKey); err != nil {
		log.Printf("啟動失敗：%v", err)
	}

	// 控制介面就緒：寫 control.json（先寫暫存檔再改名，主程序不會讀到一半）
	b, _ := json.Marshal(map[string]any{"port": ln.Addr().(*net.TCPAddr).Port, "token": tok})
	tmp := filepath.Join(dir, "control.json.tmp")
	if err := os.WriteFile(tmp, b, 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, filepath.Join(dir, "control.json"))
}

// StopService 關掉內建 Tailscale 與控制介面
func StopService() {
	Stop()
	svcMu.Lock()
	if svcLn != nil {
		_ = svcLn.Close()
		svcLn = nil
	}
	svcMu.Unlock()
}

func controlHandler(token string) http.Handler {
	mux := http.NewServeMux()
	reply := func(w http.ResponseWriter, v any) {
		w.Header().Set("Content-Type", "application/json")
		_ = json.NewEncoder(w).Encode(v)
	}
	mux.HandleFunc("/status", func(w http.ResponseWriter, r *http.Request) {
		reply(w, map[string]string{"state": State(), "authURL": AuthURL(), "ip": IP(), "error": LastError()})
	})
	mux.HandleFunc("/forward", func(w http.ResponseWriter, r *http.Request) {
		remote := r.URL.Query().Get("remote")
		var p int64
		var err error
		if r.URL.Query().Get("proto") == "udp" {
			p, err = ForwardUDP(remote)
		} else {
			p, err = ForwardTCP(remote)
		}
		if err != nil {
			reply(w, map[string]any{"error": err.Error()})
			return
		}
		reply(w, map[string]any{"port": p})
	})
	mux.HandleFunc("/probe", func(w http.ResponseWriter, r *http.Request) {
		ms, _ := strconv.ParseInt(r.URL.Query().Get("timeout"), 10, 64)
		if ms <= 0 {
			ms = 4000
		}
		if err := Probe(r.URL.Query().Get("remote"), ms); err != nil {
			reply(w, map[string]any{"ok": false, "error": err.Error()})
			return
		}
		reply(w, map[string]any{"ok": true})
	})
	mux.HandleFunc("/path", func(w http.ResponseWriter, r *http.Request) {
		direct, addr, relay, err := peerPath(r.URL.Query().Get("ip"))
		if err != nil {
			reply(w, map[string]any{"error": err.Error()})
			return
		}
		reply(w, map[string]any{"direct": direct, "addr": addr, "relay": relay})
	})
	mux.HandleFunc("/logout", func(w http.ResponseWriter, r *http.Request) {
		if err := Logout(); err != nil {
			reply(w, map[string]any{"error": err.Error()})
			return
		}
		reply(w, map[string]any{})
	})
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("X-Meikou-Token") != token {
			http.Error(w, "forbidden", http.StatusForbidden)
			return
		}
		mux.ServeHTTP(w, r)
	})
}
