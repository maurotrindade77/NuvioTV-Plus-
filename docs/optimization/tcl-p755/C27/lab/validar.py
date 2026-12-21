from pathlib import Path
import sys,csv
o=Path(sys.argv[1])
def rows(key):return list(csv.DictReader((o/(key+'.csv')).open()))
a=rows('orig')
b=rows('exp')
assert len(a)==len(b)==10
diff=[]
for x,y in zip(a,b):
    for k in ('caso','tipo','reserva_ms','pedidos','codigo','prazo_servidor_s','acoes'):
        assert x[k]==y[k]
    if x['prazo_exposto_s']!=y['prazo_exposto_s']:
        diff.append(x['caso'])
    assert y['prazo_exposto_s']==y['prazo_servidor_s']
assert diff==['segundo','segundo_vod','pouca_reserva','terceiro','terceiro_vod']
assert len(rows('prazos'))==18
for r in rows('prazos'):
    assert int(r['vencimento_ms'])==max(int(r['atraso_fatal_ms'])+2000,int(r['prazo_ms']))
print(len(a),'pares HTTP,',len(diff),'prazos omitidos na base e preservados na contraprova. 18 prazos conferidos.')
