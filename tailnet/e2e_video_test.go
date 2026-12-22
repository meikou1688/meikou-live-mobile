package tailnet

// 端對端實測：真的 H.264 影片用 SRT（ffmpeg／libsrt）從「手機」經內建 Tailscale 送到
// 電腦版的轉送元件（meikou-tailnet），再由電腦上的 ffmpeg 解碼，數解碼錯誤。
// 需要 ffmpeg（含 libsrt）與電腦版元件，所以只在設定 MEIKOU_E2E_SIDECAR 時跑：
//   MEIKOU_E2E_SIDECAR=/path/meikou-tailnet [E2E_RATE_KBPS=3000] [E2E_LOSS=0.01] go test -run TestE2EVideo -v
// E2E_RATE_KBPS／E2E_LOSS 模擬 4G 上傳頻寬與掉包（在手機 APP 和轉送埠之間）；
// E2E_PACE_KBPS 模擬 APP 的 SrtPacer（平均排開送出）；E2E_BITRATE 影片位元率；E2E_DIRECT=1 不經 Tailscale 當對照組。
//
// 2026-12-22 實測（4.5 Mbps 影片，除非另外註明）：
//   不限速                                  → 0 錯誤（內建 Tailscale 本身不會弄壞畫面）
//   限速 8 Mbps、緩衝 200 ms                 → 272 行錯誤（不經 Tailscale 也一樣壞：關鍵畫面的爆量被丟）
//   同上＋排開送出 6.95 Mbps                 → 0 錯誤
//   2% 掉包＋排開 6.95 Mbps（1.5 倍）         → 414 行錯誤；排開 9 Mbps（2 倍）→ 0 錯誤
//   2.5 Mbps 影片、限速 6 Mbps、2% 掉包、排開 5.2 Mbps → 0 錯誤

import (
	"bufio"
	"context"
	"encoding/json"
	"fmt"
	"math/rand"
	"net"
	"os"
	"os/exec"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"testing"
	"time"
)

func TestE2EVideo(t *testing.T) {
	bin := os.Getenv("MEIKOU_E2E_SIDECAR")
	if bin == "" {
		t.Skip("沒有設定 MEIKOU_E2E_SIDECAR")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Minute)
	defer cancel()
	controlURL := startControl(t, false)

	// 電腦端：本機 SRT 監聽埠（和 Studio 的手機攝影機一樣）
	l, _ := net.ListenPacket("udp", "127.0.0.1:0")
	srtPort := l.LocalAddr().(*net.UDPAddr).Port
	l.Close()
	cmd := exec.CommandContext(ctx, bin, "-dir", t.TempDir(), "-hostname", "studio", "-control-url", controlURL)
	cmd.Env = append(os.Environ(), "MEIKOU_TAILNET_TEST=1")
	stdin, _ := cmd.StdinPipe()
	stdout, _ := cmd.StdoutPipe()
	if err := cmd.Start(); err != nil {
		t.Fatal(err)
	}
	defer func() { stdin.Close(); _ = cmd.Wait() }()
	fw, _ := json.Marshal(map[string]any{"cmd": "forward", "tcp": []int{}, "udp": []int{srtPort}})
	_, _ = stdin.Write(append(fw, '\n'))
	var studioIP string
	sc := bufio.NewScanner(stdout)
	for sc.Scan() {
		var e struct{ State, IP string }
		_ = json.Unmarshal(sc.Bytes(), &e)
		if e.State == "Running" && e.IP != "" {
			studioIP = e.IP
			break
		}
	}
	go func() {
		for sc.Scan() {
		}
	}()
	if studioIP == "" {
		t.Fatal("電腦端元件沒有啟動")
	}

	const pass = "abcdefghij0123456789"
	recv := exec.CommandContext(ctx, "ffmpeg", "-hide_banner", "-loglevel", "warning", "-progress", "pipe:2", "-stats_period", "1",
		"-i", fmt.Sprintf("srt://127.0.0.1:%d?mode=listener&latency=200000&passphrase=%s&pbkeylen=16", srtPort, pass),
		"-f", "null", "-")
	var rlog strings.Builder
	var rmu sync.Mutex
	rerr, _ := recv.StderrPipe()
	if err := recv.Start(); err != nil {
		t.Fatal(err)
	}
	go func() {
		s := bufio.NewScanner(rerr)
		s.Split(scanCRLF)
		for s.Scan() {
			rmu.Lock()
			rlog.WriteString(s.Text() + "\n")
			rmu.Unlock()
		}
	}()

	// 手機端
	if err := Start(t.TempDir(), "phone", controlURL, ""); err != nil {
		t.Fatal(err)
	}
	defer Stop()
	waitState(t, "Running", 30*time.Second)
	lp, err := ForwardUDP(net.JoinHostPort(studioIP, strconv.Itoa(srtPort)))
	if err != nil {
		t.Fatal(err)
	}
	sendPort := int(lp)
	if os.Getenv("E2E_DIRECT") != "" { // 對照組：不經 Tailscale，直接送到電腦的 SRT 埠
		sendPort = srtPort
		lp = int64(srtPort)
	}
	if kbps, _ := strconv.Atoi(os.Getenv("E2E_RATE_KBPS")); kbps > 0 || os.Getenv("E2E_LOSS") != "" {
		loss, _ := strconv.ParseFloat(os.Getenv("E2E_LOSS"), 64)
		sendPort = shaper(t, int(lp), kbps, loss)
		t.Logf("模擬 4G：上傳 %d kbps、掉包 %.1f%%", kbps, loss*100)
	}

	if pk, _ := strconv.Atoi(os.Getenv("E2E_PACE_KBPS")); pk > 0 {
		// 和手機 APP 的 SrtPacer 一樣：把封包平均排開，不丟（佇列 4096）
		sendPort = shaper(t, sendPort, pk, 0, true)
		t.Logf("平均排開送出：%d kbps", pk)
	}

	secs := 20
	if v, _ := strconv.Atoi(os.Getenv("E2E_SECONDS")); v > 0 {
		secs = v
	}
	bitrate := os.Getenv("E2E_BITRATE")
	if bitrate == "" {
		bitrate = "4500k"
	}
	send := exec.CommandContext(ctx, "ffmpeg", "-hide_banner", "-loglevel", "error", "-re",
		"-f", "lavfi", "-i", "testsrc2=size=1080x1920:rate=30", "-t", strconv.Itoa(secs),
		"-c:v", "libx264", "-preset", "veryfast", "-tune", "zerolatency", "-b:v", bitrate, "-maxrate", bitrate, "-bufsize", bitrate, "-g", "60",
		"-f", "mpegts",
		fmt.Sprintf("srt://127.0.0.1:%d?latency=1000000&passphrase=%s&pbkeylen=16&streamid=cam&pkt_size=1316"+os.Getenv("E2E_SRTOPTS"), sendPort, pass))
	if out, err := send.CombinedOutput(); err != nil {
		t.Logf("傳送端：%v %s", err, out)
	}
	time.Sleep(3 * time.Second)
	_ = recv.Process.Signal(os.Interrupt)
	_ = recv.Wait()
	rmu.Lock()
	log := rlog.String()
	rmu.Unlock()
	frames := 0
	for _, m := range regexp.MustCompile(`frame=\s*(\d+)`).FindAllStringSubmatch(log, -1) {
		frames, _ = strconv.Atoi(m[1])
	}
	errs := 0
	for _, line := range strings.Split(log, "\n") {
		if strings.Contains(line, "Error during demuxing") || strings.Contains(line, "Error retrieving a packet") {
			continue // 傳送端結束連線
		}
		if strings.Contains(line, "error") || strings.Contains(line, "concealing") || strings.Contains(line, "corrupt") || strings.Contains(line, "Invalid") {
			errs++
		}
	}
	t.Logf("送出 %d 秒（%d 格），電腦解出 %d 格，解碼錯誤 %d 行", secs, secs*30, frames, errs)
	if errs > 0 {
		lines := strings.Split(log, "\n")
		for i, line := range lines {
			if i > 30 {
				break
			}
			if strings.Contains(line, "error") || strings.Contains(line, "concealing") || strings.Contains(line, "corrupt") {
				t.Log(line)
			}
		}
	}
	if frames < secs*30*9/10 || errs > 0 {
		t.Errorf("畫面不完整")
	}
}

// shaper：模擬 4G 上傳。手機 APP → 這裡 → 轉送埠；限速（超過 200 毫秒的排隊就丟）與隨機掉包。
func shaper(t *testing.T, dst, kbps int, loss float64, pace ...bool) int {
	paceOnly := len(pace) > 0 && pace[0]
	in, err := net.ListenPacket("udp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	out, err := net.DialUDP("udp", nil, &net.UDPAddr{IP: net.IPv4(127, 0, 0, 1), Port: dst})
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { in.Close(); out.Close() })
	var app net.Addr
	var amu sync.Mutex
	go func() { // 回程（導播機的確認封包）
		b := make([]byte, 2048)
		for {
			n, err := out.Read(b)
			if err != nil {
				return
			}
			amu.Lock()
			a := app
			amu.Unlock()
			if a != nil {
				_, _ = in.WriteTo(b[:n], a)
			}
		}
	}()
	q := make(chan []byte, 4096)
	go func() {
		var next time.Time
		for p := range q {
			if kbps > 0 {
				if d := time.Until(next); d > 0 {
					time.Sleep(d)
				}
				if next.Before(time.Now()) {
					next = time.Now()
				}
				next = next.Add(time.Duration(len(p)*8) * time.Second / time.Duration(kbps*1000))
			}
			_, _ = out.Write(p)
		}
	}()
	go func() {
		b := make([]byte, 2048)
		queued := time.Duration(0)
		_ = queued
		for {
			n, a, err := in.ReadFrom(b)
			if err != nil {
				close(q)
				return
			}
			amu.Lock()
			app = a
			amu.Unlock()
			if loss > 0 && rand.Float64() < loss {
				continue
			}
			// 排隊超過 200 毫秒的量就丟（像行動網路的緩衝滿了）
			if !paceOnly && kbps > 0 && len(q) > kbps*1000/8/1332/5 {
				continue
			}
			p := make([]byte, n)
			copy(p, b[:n])
			q <- p
		}
	}()
	return in.LocalAddr().(*net.UDPAddr).Port
}

func scanCRLF(data []byte, atEOF bool) (int, []byte, error) {
	for i, c := range data {
		if c == '\n' || c == '\r' {
			return i + 1, data[:i], nil
		}
	}
	if atEOF && len(data) > 0 {
		return len(data), data, nil
	}
	return 0, nil, nil
}
