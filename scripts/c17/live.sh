#!/usr/bin/env bash
set -euo pipefail
cd app/src/androidTest/assets
clip() {
  ffmpeg -hide_banner -loglevel error -y -f lavfi -i "testsrc2=size=$1:rate=15" \
    -f lavfi -i sine=frequency=660:sample_rate=48000 -t "$2" \
    -vf "drawtext=text='%{pts\\:hms}':fontcolor=white:box=1:fontsize=18:x=8:y=6" \
    -c:v libx264 -preset veryfast -pix_fmt yuv420p -g 15 -bf 0 -b:v "$3" -c:a aac -b:a 64k "$4"
}
clip 320x180 9 300k c17-low.ts
clip 640x360 9 1150k c17-high.ts
clip 1280x720 9 3000k c17-tall.ts
clip 320x180 8 300k c17-window.ts
ffmpeg -loglevel error -y -i c17-window.ts -c copy -f segment -segment_time 2 -reset_timestamps 1 c17-step-%d.ts
for type in a v; do
    ffmpeg -loglevel error -y -i c17-low.ts -map "0:$type" -c copy "c17-$type.ts"
done
