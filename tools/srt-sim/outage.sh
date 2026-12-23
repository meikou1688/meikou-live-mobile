#!/bin/bash
# 模擬斷訊（進隧道、換基地台）：第 <開始> 秒起整個網路不通 <多久> 秒，看電腦幾秒後又有畫面。
# 用法：[OLD_RECONNECT=1] ./outage.sh <名稱> <總秒數> <開始秒> <多久秒> [netem 參數…]
# 接收端和電腦版一樣：SRT 監聽，斷線後等 1 秒重新監聽；每次連線存成一個 <名稱>.<n>.ts
W=${WORK:-/tmp/srt-sim}
N=$1; SECS=$2; AT=$3; LEN=$4; shift 4
P=$((9300 + RANDOM % 600)); L=$((P+1000))
rm -f $N.*.ts $N.listen
$W/netem -listen 127.0.0.1:$P -to 127.0.0.1:$L -blackat ${AT}s -blackfor ${LEN}s "$@" 2>$N.netem &
NP=$!
T0=$(date +%s.%N)
(for i in 1 2 3 4 5 6 7 8 9; do
  ffmpeg -hide_banner -loglevel error -i "srt://127.0.0.1:$L?mode=listener&latency=200000&passphrase=meikoutest123&pbkeylen=16" -c copy -f mpegts $N.$i.ts 2>>$N.listen
  echo "[$(echo "$(date +%s.%N) - $T0" | bc)s] receiver $i closed" >>$N.listen
  sleep 1
done) &
RP=$!
sleep 1
EXT=${CODEC:-h264}
V=""; for b in ${RATES:-400 700 1000 1500 2000 2500 3000 3500 4000 4500}; do V="$V br$b.$EXT:$b"; done
timeout $((SECS+30)) $W/harness/build/install/rehar/bin/rehar app 127.0.0.1 $P "streamid=CAM1&passphrase=meikoutest123&latency=1000" $SECS 1 $V 2>&1 | grep -v JAVA > $N.send
kill $RP $NP 2>/dev/null
pkill -P $RP 2>/dev/null
wait 2>/dev/null
grep "^\[" $N.send
for f in $N.*.ts; do [ -s $f ] && echo "$f frames=$(ffprobe -v error -count_packets -select_streams v -show_entries stream=nb_read_packets -of csv=p=0 $f | head -1)"; done
true
