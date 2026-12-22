"""Recalcula o erro teórico dos destinos da matriz, variando só o relógio editorial de B."""
import csv, sys
from pathlib import Path
folder=Path(sys.argv[1])
out=csv.writer(sys.stdout,lineterminator='\n')
out.writerow(['version','shift_ms','cases','within_window','behind','ahead','min_ms','max_ms','closer_than_default'])
for ver in ['C29','C30']:
    data=list(csv.DictReader((folder/ver/'steps.csv').open()))
    rows=[r for r in data if r['is_deliberate']=='false' and r['follows_live']=='false']
    if len(rows)!=2403 or any(r['verified_ms']!='null' for r in rows): raise ValueError(ver)
    for shift in [-15015,0,15015]:
        # B's ordering, URLs and durations are unchanged. The player does not know the editorial origin.
        pairs=[(int(x['actual_if_default_ms']),int(x['reference_ms'])-shift) for x in rows]
        error=[x-y for x,y in pairs if 0<=y<150150]
        out.writerow([ver,shift,len(rows),len(error),sum(e<0 for e in error),sum(e>0 for e in error),
                      min(error),max(error),sum(x>105105 for x,y in pairs)])
