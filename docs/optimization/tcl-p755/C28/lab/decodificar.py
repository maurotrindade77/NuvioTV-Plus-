from pathlib import Path
from subprocess import check_output
import csv,hashlib,numpy as np
def ff(src,*args):
    return check_output(['ffmpeg','-nostdin','-v','error','-threads','1','-i',str(src),*args])
def markers(file):
    raw=ff(file,'-an','-vf','crop=1560:8:224:784,scale=195:1','-pix_fmt','gray','-f','rawvideo','-')
    a=np.frombuffer(raw,dtype='uint8').reshape(-1,195)
    assert np.all(a[:,6]>170)
    return (a[:,16:196:10]>160).astype('int64')@(1<<np.arange(18))
def sound(file):
    result=[]
    for j in range(5):
        raw=ff(file,'-ss',str(.75+j*3.003),'-t','1','-map','0:a:0','-f','s16le','-ar','48000','-ac','1','-')
        samples=np.frombuffer(raw,dtype='<i2')
        peak=np.argmax(abs(np.fft.rfft(samples)))*48000/len(samples)
        assert len(samples)>47980 and abs(peak-round(peak/10)*10)<3
        result.append(round((peak-350)/10))
    return result

import sys,tempfile
media,out=map(Path,sys.argv[1:])
ledger=(media/'timeline.sha256').read_bytes()
assert hashlib.sha256(ledger).hexdigest()=='39c10e4017b6fabc386febb703b0d7f0ed3840a628af8f271c66e9db8b0765b1'
for line in ledger.decode().splitlines():
    sig,name=line.split()
    assert hashlib.sha256((media/name).read_bytes()).hexdigest()==sig

def packet_time(raw,kind):
    import json
    data=json.loads(check_output(['ffprobe','-v','error','-select_streams',kind,'-show_packets',
        '-show_entries','packet=pts,duration','-of','json',str(raw)]))
    a=sorted((int(p['pts']),int(p['duration'])) for p in data['packets'])
    points=[b[0]-x[0]-x[1] for x,b in zip(a,a[1:])]
    return a[0][0],a[-1][0]+a[-1][1],max(map(abs,points))
rows=[]
with tempfile.TemporaryDirectory() as work:
    f=Path(work)/'grupo.ts'
    for n in range(50,96,5):
        data=b''.join((media/f'{i:05d}.ts').read_bytes() for i in range(n,n+5))
        f.write_bytes(data)
        video=markers(f)
        audio=sound(f)
        assert list(video)==list(range(n*72,(n+5)*72))
        assert audio==list(range(n,n+5))
        v0,v1,vd=packet_time(f,'v:0')
        a0,a1,ad=packet_time(f,'a:0')
        rows.append(dict(bloco=n,bytes=len(data),sha256=hashlib.sha256(data).hexdigest(),
            primeiro=video[0],ultimo=video[-1],quadros=len(video),tons=' '.join(map(str,audio)),
            v_inicio=v0,v_fim=v1,a_inicio=a0,a_fim=a1,variacao_video=vd,variacao_audio=ad,
            salto_video=v0-rows[-1]['v_fim'] if rows else None,
            salto_audio=a0-rows[-1]['a_fim'] if rows else None))
with (out/'decodificacao.csv').open('w') as f:
    w=csv.DictWriter(f,list(rows[0]),lineterminator='\n')
    w.writeheader()
    w.writerows(rows)
print(len(rows),'blocos',sum(r['quadros'] for r in rows),'quadros',len(rows)*5,'tons')
