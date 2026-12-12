#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
ffmpeg -nostdin -v error -y -f lavfi -i "testsrc2=size=192x108:rate=10:duration=900" \
  -f lavfi -i "sine=frequency=440:sample_rate=32000:duration=900" \
  -vf "format=yuv420p" -c:v libx264 -profile:v baseline -preset veryfast -threads 2 \
  -b:v 56k -maxrate 80k -bufsize 112k -g 20 -keyint_min 20 -sc_threshold 0 \
  -af "volume=0.16" -c:a aac -b:a 24k -movflags +faststart -map_metadata -1 c17-vod.mp4
ffprobe -v error -show_entries stream=codec_name,duration,width,height:format=size,duration -of json c17-vod.mp4
