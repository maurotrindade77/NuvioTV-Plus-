set -eu
for spec in 3840x2160 1920x1080; do
    ffmpeg -nostdin -y -loglevel error -f lavfi -i "testsrc2=s=$spec:r=24000/1001" -f lavfi -i "anullsrc=channel_layout=5.1:sample_rate=48000" -t 6.006 -pix_fmt yuv420p10le -c:v libx265 -preset ultrafast -x265-params "pools=2:frame-threads=1:log-level=error:keyint=24:bframes=0" -color_trc smpte2084 -color_primaries bt2020 -colorspace bt2020nc -b:v 6046k -c:a aac -b:a 192k "$spec-end.mp4"
    ffmpeg -nostdin -y -loglevel error -i "$spec-end.mp4" -c copy -movflags +faststart "$spec-start.mp4"
done
