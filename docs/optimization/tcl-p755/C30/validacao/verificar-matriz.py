"""Compara decisões executadas pelo WindowAudit com a mesma mídia sintética."""
import csv, json, sys
from pathlib import Path
root=Path(sys.argv[1])
def get(rev,name):
    return list(csv.DictReader((root/rev/(name+'.csv')).open()))
a,b=get('C29','steps'),get('C30','steps')
def require(cond):
    if not cond: raise ValueError('Falha de continuidade na matriz')
require(len(a)==len(b)==6006)
def shift(r):
    return int(r['actual_if_default_ms']) - int(r['reference_ms'])
def metrics(data):
    return dict(positions=len(data),min_ms=min(map(shift,data)),max_ms=max(map(shift,data)),forward=sum(shift(r)>0 for r in data))
changed=[]
for x,y in zip(a,b):
    require(all(x[k]==y[k] for k in ('is_deliberate','requested_ms','follows_live','reference_ms','verified_ms')))
    if x!=y:
        require(x['is_deliberate']=='false' and x['follows_live']=='false')
        require(shift(x)<=shift(y)<=0)
        changed.append(y)
require(len(changed)==2403)
details={}
for ver,rows in [('C29',a),('C30',b)]:
    auto=[r for r in rows if r['is_deliberate']=='false']
    cases={r['case']:r for r in get(ver,'matrix')}
    require(len(cases)==17)
    details[ver]=dict(automatic=metrics(auto),directed=len(cases),boundary_ms={
        k:int(r['default_if_null_ms'] if r['destination_ms']=='null' else r['destination_ms'])-int(r['expected_scene_ms'])
        for k,r in cases.items() if k in ['live48050','live48051','live51135']})
require(all(x==y for x,y in zip(get('C29','matrix'),get('C30','matrix')) if x['case'] not in {'live48050','live41000'}))
print(json.dumps(dict(grid_per_version=len(a),changes=len(changed),result=details),indent=2))
