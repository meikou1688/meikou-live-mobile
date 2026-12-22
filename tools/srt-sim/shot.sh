#!/bin/bash
# shot.sh name : frames + snapshot at 10s and 20s side by side
N=$1
F=$(ffprobe -v error -count_frames -select_streams v -show_entries stream=nb_read_frames -of csv=p=0 $N.ts)
ffmpeg -hide_banner -v error -y -ss 10 -i $N.ts -frames:v 1 -vf scale=180:320 ${N}_a.png
ffmpeg -hide_banner -v error -y -ss 20 -i $N.ts -frames:v 1 -vf scale=180:320 ${N}_b.png
echo "$N frames=$F"
