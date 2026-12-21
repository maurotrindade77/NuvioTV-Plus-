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

import tempfile,sys
z=Path(sys.argv[1])
media=z/'c27study-timeline'
other=z/'c27cover-timeline'
third=z/'c27gate-timeline'
fourth=z/'c27start-timeline'
ledger=(media/'timeline.sha256').read_bytes()
assert ledger==(fourth/'timeline.sha256').read_bytes()==(third/'timeline.sha256').read_bytes()==(other/'timeline.sha256').read_bytes()
assert hashlib.sha256(ledger).hexdigest()=='39c10e4017b6fabc386febb703b0d7f0ed3840a628af8f271c66e9db8b0765b1'
for line in ledger.decode().splitlines():
    sig,name=line.split()
    for origin in (media,other,third,fourth):
        assert hashlib.sha256((origin/name).read_bytes()).hexdigest()==sig
rows=[]
with tempfile.TemporaryDirectory() as work:
    for first in [45,50,55,60,65,70,75,80,85,90,95,100]:
        file=Path(work)/'five.ts'
        data=b''.join((media/f'{i:05d}.ts').read_bytes() for i in range(first,first+5))
        file.write_bytes(data)
        video=markers(file)
        tones=sound(file)
        assert list(video)==list(range(first*72,(first+5)*72))
        assert tones==list(range(first,first+5))
        rows.append(dict(clip=first,bytes=len(data),sha256=hashlib.sha256(data).hexdigest(),
                         primeiro=video[0],ultimo=video[-1],quadros=len(video),tons=' '.join(map(str,tones))))
with (z/'dados'/'midia.csv').open('w') as f:
    w=csv.DictWriter(f,list(rows[0]),lineterminator='\n')
    w.writeheader()
    w.writerows(rows)
print(len(rows),sum(r['quadros'] for r in rows),'quadros',len(rows)*5,'tons')
