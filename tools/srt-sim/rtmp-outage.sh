#!/bin/bash
# 模擬直接推平台（RTMP）時網路整個不通，看多久接回來。需要 root（用 iptables 擋本機那一個埠，結束會移除）。
# 用法：SINK=<meikou-live-studio>/tools/rtmp_sink.py [OLD_RECONNECT=1] ./rtmp-outage.sh <名稱> <總秒數> <開始秒> <多久秒> <影片.h264>
W=${WORK:-/tmp/srt-sim}
N=$1; SECS=$2; AT=$3; LEN=$4; V=$5
P=$((9700 + RANDOM % 200))
unblock() { iptables -D INPUT -i lo -p tcp --dport $P -j DROP; iptables -D INPUT -i lo -p tcp --sport $P -j DROP; } 2>/dev/null
trap unblock EXIT
python3 "$SINK" --port $P --report $N.json --seconds $((SECS+5)) >/dev/null 2>&1 &
sleep 0.5
timeout $((SECS+10)) $W/harness/build/install/rehar/bin/rehar rtmp rtmp://127.0.0.1:$P/live/key "$V" $SECS > $N.rtmp 2>&1 &
H=$!
sleep $AT; iptables -I INPUT -i lo -p tcp --dport $P -j DROP; iptables -I INPUT -i lo -p tcp --sport $P -j DROP
sleep $LEN; unblock
wait $H
grep "^\[" $N.rtmp
