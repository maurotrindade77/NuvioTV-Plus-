"""Link the synthetic server's target to the initial sampled player clock and image."""
from pathlib import Path
import csv,sys,re
base=Path(sys.argv[1])
def read(file):
    with (base/(file+'.csv')).open() as f:
        yield from csv.DictReader(f)
cases={}
for x in read('eventos'):
    rec=dict(re.findall(r'(\w+)=([^ ]+)',x['dado']))
    cases.setdefault((x['versao'],x['caso']),[]).append(rec)
table=[]
for s in read('cenas'):
    version,case=s['versao'],s['caso']
    events=cases[version,case]
    switch,=[x for x in events if 'sportSwitch' in x]
    t=int(switch['sportSwitch'])
    ticks=[x for x in events if 'sportTick' in x and int(x['sportTick'])<t]
    new=[x for x in events if 'sportTick' in x and int(x['sportTick'])>t and x['id']!=ticks[-1]['id'] and int(x['seq'])>=0 and x.get('pos')!='null']
    active=next(x for x in new if x['playing']=='true')
    actions=[x for x in events if x.get('phase')=='hls_handoff' and x.get('event')=='verified']
    seeks=[x for x in events if 'sportSeek' in x and int(x['sportSeek'])>t and x['reason']=='1']
    actual=int(switch['absolute'])+(int(switch['proposed'])-int(switch['old']))
    def delta(x):return int(x['seq'])*int(x['step'])*3003+int(x['pos'])-actual
    pics=[x for x in events if 'visual' in x and x['id']==active['id'] and int(x['t'])>=int(active['sportTick'])]
    pic=pics[0]
    data=dict(versao=version,caso=case,verificado=len(actions),instante_no_comando=switch['absolute'],instante_na_captura=actual,
        alvo_na_captura=actual-int(switch['newOrigin'])*3003,seek_observado=' '.join(x['to'] for x in seeks),
        primeiro_relogio_ms=delta(new[0]),primeiro_ativo_ms=delta(active),
        erro_imagem_ms=s['erro_inicial_ms'],erro_imagem_captura_ms=int(s['erro_inicial_ms'])-actual+int(switch['absolute']),
        tempo_imagem_ms=s['relogio_0s'],avanco_imagem_5s=s['delta_5s'],
        ativo_em_ms=int(active['sportTick'])-t,imagem_ativa=pic['visual'],
        imagem_ativa_em_ms=int(pic['t'])-t,erro_imagem_ativa_ms=round(int(pic['visual'])*1001/24)-actual,
        avanco_5s_ms=int(s['delta_5s'])+round(int(s['anterior'])*1001/24)-actual)
    table.append(data)
with (base/'correspondencia.csv').open('w') as f:
    w=csv.DictWriter(f,list(table[0]),lineterminator='\n')
    w.writeheader()
    w.writerows(table)
