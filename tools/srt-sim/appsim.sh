#!/bin/bash
# 模擬一次：RootEncoder（APP 的 SRT）→ SrtPacer → netem（4G 狀況）→ ffmpeg SRT 接收端（和電腦版一樣）
# 用法：MTU=… OVERHEAD=… ./appsim.sh <名稱> <排開送出 0/1> <秒數> <netem 參數…>
# 影片檔 br400.h264 … br2500.h264 放在目前資料夾（見 README）
W=${WORK:-/tmp/srt-sim}
# appsim.sh <name> <pace 0/1> <secs> <netem args...>
N=$1; PACE=$2; SECS=$3; shift 3
P=$((9300 + RANDOM % 600)); L=$((P+1000))
$W/netem -listen 127.0.0.1:$P -to 127.0.0.1:$L "$@" 2>$N.netem &
NP=$!
rm -f $N.ts
timeout $((SECS+40)) ffmpeg -hide_banner -loglevel error -i "srt://127.0.0.1:$L?mode=listener&latency=200000&passphrase=meikoutest123&pbkeylen=16" -c copy -f mpegts $N.ts 2>$N.listen &
sleep 1
V=""; for b in 400 700 1000 1500 2000 2500 3000 3500 4000 4500; do V="$V br$b.h264:$b"; done
timeout $((SECS+30)) $W/harness/build/install/rehar/bin/rehar app 127.0.0.1 $P "streamid=CAM1&passphrase=meikoutest123&latency=1000" $SECS $PACE $V 2>&1 | grep -v JAVA > $N.send
wait %2 2>/dev/null
kill $NP 2>/dev/null
E=$(ffmpeg -hide_banner -v error -i $N.ts -f null - 2>&1 | grep -c "error\|concealing")
F=$(ffprobe -v error -count_frames -select_streams v -show_entries stream=nb_read_frames -of csv=p=0 $N.ts)
echo "$N: decode_error_lines=$E frames=$F/$((SECS*30)) | $(tail -1 $N.netem)"
