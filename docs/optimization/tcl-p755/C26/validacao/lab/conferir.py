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

rows=[]
for case,first in [('tardio',70),('lento',70),('vod',70),('destino',55)]:
    file=Path(case+'.ts')
    data=file.read_bytes()
    original=b''.join(Path('media/%05d.ts'%i).read_bytes() for i in range(first,first+5))
    assert data==original
    picture=markers(file)
    audio=sound(file)
    assert list(picture)==list(range(72*first,72*(first+5)))
    assert audio==list(range(first,first+5))
    rows.append(dict(caso=case,bytes=len(data),sha256=hashlib.sha256(data).hexdigest(),
        primeiro=picture[0],ultimo=picture[-1],quadros=len(picture),tons=' '.join(map(str,audio))))
with open('decodificacao.csv','w') as f:
    w=csv.DictWriter(f,list(rows[0]),lineterminator='\n')
    w.writeheader()
    w.writerows(rows)
