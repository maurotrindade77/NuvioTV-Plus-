"""Summarize numeric events from medir.py. Counts are samples, not frames actually seen."""
from pathlib import Path
import csv, sys, re, collections
base=Path(sys.argv[1])/'data'/sys.argv[2]
def read(file):
    with (base/(file+'.csv')).open() as f:
        yield from csv.DictReader(f)
def save(file,rows):
    with (base/(file+'.csv')).open('w') as f:
        w=csv.DictWriter(f,rows[0].keys(),lineterminator='\n')
        w.writeheader()
        w.writerows(rows)
groups=collections.defaultdict(list)
for item in read('eventos'):
    groups[item['versao'],item['caso']].append(dict(re.findall(r'(\w+)=([^ ]+)',item['dado'])))
out=[]
for (version,case),events in groups.items():
    actions=[s['event'] for s in events if 'sportAction' in s]
    active=[s for s in events if s.get('playing')=='true' and 'sportTick' in s]
    players=sorted({s['id'] for s in active})
    for player in players:
        ticks=[s for s in active if s['id']==player]
        a,b=ticks[0],ticks[-1]
        out.append(dict(versao=version,caso=case,player=player,amostras=len(ticks),
            primeira_ms=a['sportTick'],ultima_ms=b['sportTick'],
            resolucao=' '.join(sorted({s['resolution'] for s in ticks})),
            velocidades=' '.join(sorted({s['speed'] for s in ticks})),
            video_inicio=a['frames'],video_fim=b['frames'],audio_inicio=a['audio'],audio_fim=b['audio'],
            descartes_inicio=a['drop'],descartes_fim=b['drop'],acoes_caso=' '.join(actions)))
save('reproducao',out)
