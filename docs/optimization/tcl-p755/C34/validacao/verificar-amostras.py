"""Preserva lacunas de telemetria. A mídia de entrada não prova o tamanho da saída física."""
from pathlib import Path
from subprocess import check_output
import sys, re, hashlib, json

root,media = map(Path,sys.argv[1:3])

def require(value,reason):
    if not value:
        raise ValueError(reason)

ledger=(media/'timeline.sha256').read_bytes()
for line in ledger.decode().splitlines():
    digest,name=line.split()
    require(Path(name).name==name and hashlib.sha256((media/name).read_bytes()).hexdigest()==digest,name)

def frames(path):
    sizes=check_output(["ffprobe","-loglevel","error","-select_streams","v:0","-show_entries","frame=width,height","-of","csv=p=0",path],text=True)
    dimensions=[line.rstrip(",") for line in sizes.splitlines() if line]
    require(dimensions and set(dimensions)=={"1920,1080"},path)
    return len(dimensions)

def markers(clip):
    raw=check_output(["ffmpeg","-nostdin","-v","error","-threads","1","-i",clip,
                      "-an","-vf","crop=1560:8:224:784,scale=195:1","-pix_fmt","gray","-f","rawvideo","-"])
    require(len(raw)%195==0,"marker sizes")
    for i in range(0,len(raw),195):
        require(raw[i+6]>170,"sync")
        yield sum((raw[i+16+j*10]>160)<<j for j in range(18))

def rows(content,name):
    return [dict(re.findall(r'(\w+)=([^\s]+)',v)) for v in re.findall(r'\b'+name+'=[^\n]+',content)]

data=dict(timeline_sha256=hashlib.sha256(ledger).hexdigest(),
          source_frames_1080p=frames(media/'timeline.m3u8'), source_format="H.264 1920x1080",
          missing_output_metadata=[])
for lab in ['A','C','A-long','C-long']:
    folder=root/('tcl-repair-'+lab)/('repair-'+lab)
    require((folder/'timeline.sha256').read_bytes()==ledger,"Divergent playback sample")
    text=(folder/'full/observations.txt').read_text()
    result={'samples':0,'reported_1080p':0,'unknown':0}
    for case in text.split('sportCase=')[1:]:
        ticks=[r for r in rows(case,'sportTick') if r['playing']=='true']
        require(any(t['resolution']=='1920x1080' for t in ticks),case.split()[0])
        for i,tick in enumerate(ticks):
            result['samples']+=1
            require(tick['speed']=='1.0','speed')
            if tick['resolution']=='1920x1080':
                result['reported_1080p']+=1
                continue
            result['unknown']+=1
            require(tick['resolution']=='nullxnull' and tick['frames']=='null' and tick['drop']=='null',tick)
            now=int(tick['sportTick'])
            fatal=next(r for r in rows(case,'sportFatal') if int(r['sportFatal'])>=now)
            gap=int(fatal['sportFatal'])-now
            require(0 <= gap <= 250 and fatal['code']=='2004','error not adjacent')
            require(0<i<len(ticks)-1 and ticks[i-1]['resolution']=='1920x1080' and ticks[i+1]['resolution']=='1920x1080','before or after')
            image,=[int(r['visual']) for r in rows(case,'visual') if int(r['t'])==now and r['id']==tick['id']]
            segment=media/f'{image//72:05d}.ts'
            require(list(markers(segment))[image%72]==image,'marker mismatch')
            data['missing_output_metadata'].append(dict(lab=lab,case=case.split()[0],time_ms=now,
                observed_output_size=None,frame_id=image,source_segment=segment.name,
                source_frames_1080p=frames(segment),ms_to_error=gap,previous=ticks[i-1],during=tick,next=ticks[i+1]))
    data[lab]=result
print(json.dumps(data,indent=2))
