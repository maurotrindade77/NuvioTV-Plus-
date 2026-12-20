import csv
from pathlib import Path
from subprocess import check_output
import sys
import numpy as np

root = Path(sys.argv[1])

def decode(name):
    args = ['ffmpeg','-loglevel','error','-threads','1','-i',str(root/name)]
    raw = check_output(args+['-an','-vf','crop=1560:8:224:784,scale=195:1',
                             '-pix_fmt','gray','-f','rawvideo','-'])
    pixels = np.frombuffer(raw,dtype='uint8').reshape(-1,195)
    assert np.all(pixels[:,6]>170)
    flags = pixels[:,16:196:10]>160
    frames = flags.astype('int64') @ (1 << np.arange(18))
    assert len(frames)==72 and np.all(np.diff(frames)==1),name
    audio = check_output(args+['-ss','0.75','-t','1','-map','0:a:0','-f','s16le',
                               '-ar','48000','-ac','1','-'])
    samples = np.frombuffer(audio,dtype='<i2')
    peak = int(round(np.argmax(abs(np.fft.rfft(samples))) * 48000 / len(samples)))
    assert len(samples)>=47999 and abs(peak-round(peak/10)*10)<3
    pts = check_output(['ffprobe','-v','error','-select_streams','v:0',
                        '-show_entries','stream=start_pts','-of','csv=p=0',str(root/name)])
    return int(frames[0]), round((peak-350)/10), int(pts.splitlines()[0])


# C24 detector applied to real HTTP response bodies. Decode each unique byte stream once.
from hashlib import sha256
from collections import Counter
cache={}
with open(root/'http.csv') as data, open(root/'marcadores.csv','w') as out:
    w=csv.writer(out,lineterminator='\n')
    w.writerow(['id','midia','caso','arquivo','sha256','alvo','pts','quadro_inicial','quadro_final','segmento_som','erro_imagem_ms','erro_som_ms'])
    for r in csv.DictReader(data):
        if not r['arquivo']: continue
        f=root/r['arquivo']
        h=sha256(f.read_bytes()).hexdigest()
        if h not in cache:cache[h]=decode(f.name)
        picture,sound,t=cache[h]
        n=int(r['n'])
        expected=Path('media',f'{n:05d}.ts')
        assert (f.read_bytes()==expected.read_bytes())==(r['igual']=='true')
        assert t==int(Path(str(expected)+'.pts').read_text().splitlines()[0])
        dv=round((picture-n*72)*1001/24)
        da=(sound-n)*3003
        assert dv==da=={'pulou':3003,'repetido':-3003}.get(r['caso'],0)
        w.writerow([r['id'],r['midia'],r['caso'],f.name,h,n,t,picture,picture+71,sound,dv,da])
print('conteudos_decodificados',len(cache))
