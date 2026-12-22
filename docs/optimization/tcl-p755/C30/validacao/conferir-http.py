"""Compara respostas, corpo, orçamento de pedidos e decisão do leitor em loopback."""
import json,sys,csv
def read(p):
    with open(p) as f: rows=list(csv.DictReader(f))
    if len(rows)!=25 or len({x['caso'] for x in rows})!=25: raise ValueError('Amostras')
    return rows
old,new=map(read,sys.argv[1:])
fixed=['caso','sinal_programado_ms','inicial_ms','pedidos','http','retry_after_s','bytes','integro','acoes']
for a,b in zip(old,new):
    for field in fixed:
        if a[field]!=b[field]: raise ValueError((a['caso'],field))
print(json.dumps(dict(cases=len(new),requests=sum(int(r['pedidos']) for r in new),
    valid=sum(r['integro']=='true' for r in new),equal_columns=fixed),indent=2))
