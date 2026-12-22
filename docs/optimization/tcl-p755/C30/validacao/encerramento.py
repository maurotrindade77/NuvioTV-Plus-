"""Distingue a leitura dos contadores da notificação de remoção do item."""
import csv,sys,statistics,json
from pathlib import Path
p=Path(sys.argv[1])
def read(name):
    with (p/name).open() as f: return list(csv.DictReader(f))
rows=read('trocas.csv')
pairs=read('diferencas.csv')
sensitive=set()
after=[]
if len(rows)!=2*len(pairs): raise ValueError('Pares incompletos')
for r in rows:
    if not r['removal_ms'] or int(r['last_get_ms'])>=int(r['removal_ms']):
        raise ValueError('Verificar remoção '+str(r))
    if int(r['extra_gets'])>0:
        sensitive.add((r['order'],str(int(r['leg'])//2),r['repeat'],r['case']))
        after.append(dict(version=r['version'],order=r['order'],leg=int(r['leg']),case=r['case'],
            repeat=int(r['repeat']),segment=int(r['last_clip']),previous=int(r['previous_clip']),
            gets=int(r['extra_gets']),after_result_ms=int(r['last_get_ms'])-int(r['snapshot_ms']),
            before_remove_ms=int(r['removal_ms'])-int(r['last_get_ms'])))
delta=[int(a['delta']) for a in pairs if (a['order'],a['pair'],a['repeat'],a['case']) not in sensitive]
print(json.dumps(dict(trials=len(rows),equal_counts_before_and_after=not after,
    differences=after,final_get_before_removal=len(rows),pairs_equal_counts=len(delta),
    median_paired_delta_ms_equal_counts=statistics.median(delta)),indent=2))
