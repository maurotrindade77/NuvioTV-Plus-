"""Valida a entrada criada por scripts/c17/timeline.sh <diretório> 135.

Uso: python3 marcadores.py <diretório> > marcadores.csv
Decodificação real dos segmentos. A composição de falhas separadas é um modelo
de observação, não uma captura da saída do player.
"""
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

out=csv.writer(sys.stdout,lineterminator='\n')
out.writerow(['caso','segmento','quadro','id_som','pts_video','ancora','resultado','delta_video_ms','delta_audio_ms'])
for n in (23,39):
    previous,normal,future,old = [decode(name) for name in
        [f'{n-1:05d}.ts',f'{n:05d}.ts',f'{n+1:05d}.ts',f'old-{n:05d}.ts']]
    assert old[2]==normal[2] and old[:2]==previous[:2] and normal[:2]==(n*72,n)
    assert normal[2]-previous[2]==270270
    for case,picture,sound,pts,anchor,expected in [
        ('normal',normal,normal,normal[2],n,'correto'),
        ('repeticao_PTS_regular',old,old,old[2],n,'falha'),
        ('omissao_PTS_regular',future,future,normal[2],n,'falha'),
        ('som_anterior',normal,old,normal[2],n,'falha'),
        ('imagem_anterior',old,normal,old[2],n,'falha'),
        ('som_adiantado',normal,future,normal[2],n,'falha'),
        ('descontinuidade_autorizada',future,future,future[2],n+1,'correto'),
        ('salto_sem_autorizacao',future,future,future[2],n,'falha'),
    ]:
        dv=round((picture[0]-anchor*72)*1001/24)
        da=(sound[1]-anchor)*3003
        result='correto' if dv==da==0 else 'falha'
        assert result==expected
        out.writerow([case,n,picture[0],sound[1],pts,anchor,result,dv,da])
