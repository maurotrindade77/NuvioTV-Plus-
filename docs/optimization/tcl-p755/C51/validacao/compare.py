"""Medianas por operação nos três conjuntos de ensaios locais da C51."""
from pathlib import Path
import csv, statistics
base=Path(__file__).parent
def read(file):
    with (base/file).open() as f:
        return list(csv.DictReader(f))
home=read('home/home.csv')
stream=read('stream/result.csv')+read('stream/confirm.csv')
live=read('live/live.csv')+read('live/live2.csv')+read('live/live3.csv')
def comparison(title, rows, versions, field, ns, allocation):
    def pair(v):
        data=[r for r in rows if r[field]==v]
        return tuple(statistics.median(int(r[metric]) for r in data) for metric in (ns,allocation))
    a,b=map(pair,versions)
    line=[title, *a,*b, *[round((1-y/x)*100,1) for x,y in zip(a,b)]]
    print(','.join(map(str,line)))
print('operation,ns_C50,bytes_C50,ns_C51,bytes_C51,cpu_reduction_pct,alloc_reduction_pct')
comparison('home',home,['C50','C51'],'versao','cpu_ns_por_atualizacao','bytes_alocados_por_atualizacao')
for op in dict.fromkeys(r['operation'] for r in stream):
    rows=[r for r in stream if r['operation']==op]
    assert len({r['view_sha256'] for r in rows})==1 and len(rows)==8
    comparison(op, rows,['before','after'],'version','thread_cpu_ns','thread_allocated_bytes')
for op in dict.fromkeys(r['operation'] for r in live):
    rows=[r for r in live if r['operation']==op]
    assert len(rows)==90
    comparison(op,rows,['C50','C51'],'version','cpu_ns','allocated_bytes')
