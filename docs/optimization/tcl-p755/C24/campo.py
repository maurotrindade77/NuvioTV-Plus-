"""Transcrição fornecida pelo usuário, sem URL nem identificadores de conta e sessão."""
import csv
from pathlib import Path

events = [
  (2,3,312178,313755,364369,182,357,14637,7129,7130,378946,380968,385633,385866),
  (3,4,414141,417313,431010,195,353,14636,7133,7134,445593,447611,452041,452270),
]
with (Path(__file__).parent/'sport-campo.csv').open('w') as f:
    out=csv.writer(f,lineterminator='\n')
    out.writerow('antes,depois,timeout,fim_manifesto,http404,carga_id,carga_ms,reserva_ms,seq_antes,seq_depois,fatal2004,reabertura,quadro,relogio_audio,manifesto_404,404_fatal,resto_estimado,fatal_reabertura,reabertura_quadro,fatal_quadro,fatal_audio,quadro_audio'.split(','))
    for row in events:
        a,b,t,m,http,task,load,buffer,old,new,fatal,reopen,frame,audio=row
        assert t<m<http<fatal<reopen<frame<audio and b==a+1 and new==old+1
        out.writerow([*row,http-m,fatal-http,buffer-(fatal-http),reopen-fatal,
                      frame-reopen,frame-fatal,audio-fatal,audio-frame])
print('separação entre 404', events[1][4]-events[0][4])
print('diferença entre posições',105000-47569,'rebuffer',231605-229665)
print('última amostra após o quadro',464649-events[1][-2])
