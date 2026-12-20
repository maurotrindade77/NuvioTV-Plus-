"""Medianas por par. Razão apenas ilustrativa de custo da cópia em memória."""
from statistics import median
from pathlib import Path
import csv
p=Path(__file__).parent
rows=list(csv.DictReader((p/'custo.csv').open()))
def stats(values):
    med=median(values)
    return [len(values),med,median(abs(x-med) for x in values),min(values),sorted(values)[22],max(values)]
with (p/'custo-resumo.csv').open('w') as f:
    w=csv.writer(f,lineterminator='\n')
    w.writerow(['bloco','ns_por_leitura','n','mediana','dam','min','p95','max'])
    for size in (188,4096,32768):
        vals={(int(r['par']),r['monitor']):int(r['ns_cpu'])/int(r['leituras']) for r in rows if int(r['bloco'])==size}
        for mode in ['false','true','diferenca']:
            sample=[vals[i,mode] if mode!='diferenca' else vals[i,'true']-vals[i,'false'] for i in range(24)]
            w.writerow([size,mode,*[round(x,3) for x in stats(sample)]])
