#!/usr/bin/env bash
# A single continuous clock, with a frame counter burned into every picture.
set -euo pipefail
mkdir -p "$1"
cd "$1"
seconds=${2:-9900}
# A white synchronisation mark followed by the 18 low bits of the frame
# number. Instrumentation samples the synthetic video surface in memory.
markers="drawbox=x=240:y=740:w=64:h=96:c=white:t=fill"
for ((bit=0;bit<18;bit++)); do
    markers+=",drawbox=x=$((320+80*bit)):y=740:w=64:h=96:c=white:t=fill:enable='mod(trunc(n/$((1<<bit))),2)'"
done
ffmpeg -nostdin -v error -y -f lavfi -i "color=color=0x142331:s=1920x1080:r=24000/1001:d=$seconds" \
  -f lavfi -i "aevalsrc=0.125*sin(2*PI*(350+10*mod(floor(t/3.003)\,127))*t):s=48000:d=$seconds" \
  -vf "drawtext=fontfile=/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf:fontsize=58:fontcolor=white:x=300:y=430:text='TCL   %{pts\\:hms}   #%{n}',drawbox=x=300:y=540:w=1320:h=6:color=0x94edcf:t=fill,$markers" \
  -c:v libx264 -profile:v baseline -preset ultrafast -threads 3 -crf 24 -g 72 -keyint_min 72 -sc_threshold 0 \
  -af "volume=0.16" -c:a aac -b:a 48k -f hls -hls_time 3.003 -hls_list_size 0 -hls_playlist_type vod \
  -hls_segment_filename '%05d.ts' timeline.m3u8
ffprobe -v error -show_entries stream=codec_name,width,height:format=duration -of json timeline.m3u8 > probe.json
python3 - "$seconds" <<'PY'
import json,sys,pathlib
d=json.load(open('probe.json'))
assert float(d['format']['duration']) >= int(sys.argv[1])-0.1
assert {s['codec_name'] for s in d['streams']} == {'h264','aac'}
assert any(s.get('width')==1920 and s.get('height')==1080 for s in d['streams'])
clips=list(pathlib.Path('.').glob('*.ts'))
assert len(clips) >= int(int(sys.argv[1])/3.003)
print(len(clips),sum(f.stat().st_size for f in clips),d)
PY
# One old picture sequence with new, valid timestamps at each incident.
# Keep the normal VOD and the continuously advancing channel intact.
if ((seconds >= 130)); then
    for n in 23 39; do
        previous=$(printf '%05d.ts' "$((n-1))")
        next=$(printf '%05d.ts' "$n")
        ffmpeg -nostdin -v error -y -copyts -i "$previous" -c copy -output_ts_offset 3.003 \
          -mpegts_copyts 1 "old-$next"
        for clip in "$next" "old-$next"; do
            ffprobe -loglevel error -select_streams v:0 -show_entries stream=start_pts \
              -of csv=p=0 "$clip" > "$clip.pts"
        done
        test -s "$next.pts"
        cmp "$next.pts" "old-$next.pts"
    done
fi
# Check synthetic AAC independently of the video marker, including the
# repeated content with rewritten timestamps. No playback capture.
python3 - <<'AUDIO'
from pathlib import Path
import array, subprocess
with open('audio-markers.csv','w') as out:
    print('segment,expected_hz,decoded_hz',file=out)
    for clip in sorted(Path('.').glob('*.ts')):
        n=int(clip.stem.split('-')[-1])
        if n>=65: continue
        expected=350+10*((n-int(clip.stem.startswith('old-')))%127)
        raw=subprocess.check_output(['ffmpeg','-loglevel','error','-i',str(clip),'-ss','0.75','-t','1','-map','0:a:0','-f','s16le','-ac','1','-ar','48000','-'])
        data=array.array('h',raw)
        if len(data)<47999: continue
        hz=sum(a<=0<b for a,b in zip(data,data[1:]))
        print(clip.name,expected,hz,sep=',',file=out)
        assert abs(hz-expected)<=4,(clip,expected,hz)
AUDIO
sha256sum *.ts timeline.m3u8 audio-markers.csv > timeline.sha256
