# Use only the laboratory TS. The FFmpeg muxer otherwise reinserts SPS and PPS.
from pathlib import Path
import re
data=bytearray(Path('second.ts').read_bytes())
starts=[(m.start(),data[m.end()]&31) for m in re.finditer(b'\x00\x00\x00?\x01',data[:4*188])]
i=next(k for k,(_,kind) in enumerate(starts) if kind==7)
assert [kind for _,kind in starts[i:i+3]]==[7,8,5]
first,last=starts[i][0],starts[i+2][0]
assert first//188 == last//188
data[first:last]=bytes(last-first)
Path('stripped.ts').write_bytes(data)
