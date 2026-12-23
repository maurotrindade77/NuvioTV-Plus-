"""Check all generated TS files, including the last minute of each long switch."""
from pathlib import Path
from subprocess import check_output
from hashlib import sha256
from array import array
import json
import sys


def require(value, reason):
    if not value:
        raise ValueError(reason)


def stream(command, *args):
    return check_output([command, '-loglevel', 'error', *args])


def media(folder):
    ledger = (folder/'timeline.sha256').read_bytes()
    for row in ledger.decode().splitlines():
        digest, file = row.split()
        require(Path(file).name == file and sha256((folder/file).read_bytes()).hexdigest() == digest, file)
    clips = sorted(folder.glob('[0-9]*.ts'))
    require(len(clips) == 120, 'segments')
    count = 0
    last = {}
    worst = dict(video=0, audio=0)
    max_hz_error = 0
    for i, path in enumerate(clips):
        require(path.name == f'{i:05d}.ts', path)
        packets = json.loads(stream('ffprobe', '-show_packets', '-show_entries',
                                   'packet=codec_type,pts,duration', '-of', 'json', path))['packets']
        for kind in last.keys() | {'audio','video'}:
            times = sorted((int(p['pts']), int(p['duration'])) for p in packets if p['codec_type'] == kind)
            require(times, (i, kind))
            for pts, duration in times:
                if kind in last:
                    worst[kind] = max(worst[kind], abs(pts-last[kind]))
                last[kind] = pts + duration
        raw = stream('ffmpeg', '-nostdin', '-threads', '1', '-i', path, '-an', '-vf',
                     'crop=1560:8:224:784,scale=195:1', '-pix_fmt', 'gray', '-f', 'rawvideo', '-')
        require(len(raw) % 195 == 0, path)
        for offset in range(0, len(raw), 195):
            require(raw[offset+6] > 170, (i, 'sync'))
            value = sum((raw[offset+16+j*10] > 160) << j for j in range(18))
            require(value == count, (i, value, count))
            count += 1
        raw = stream('ffmpeg', '-nostdin', '-threads', '1', '-i', path, '-ss', '0.75', '-t', '1',
                     '-map', '0:a:0', '-f', 's16le', '-ac', '1', '-ar', '48000', '-')
        pcm = array('h', raw)
        require(len(pcm) >= 47999, (i, 'audio'))
        hz = sum(a <= 0 < b for a, b in zip(pcm, pcm[1:]))
        max_hz_error = max(max_hz_error, abs(hz-(350+10*i)))
    require(worst['video'] <= 2 and worst['audio'] <= 2, worst)
    require(max_hz_error <= 4, max_hz_error)
    return dict(timeline=sha256(ledger).hexdigest(), clips=len(clips), markers=count,
                pts_error_90khz=worst, max_hz_error=max_hz_error)


if __name__ == '__main__':
    print(json.dumps(media(Path(sys.argv[1])), indent=2))
