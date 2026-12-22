"""Estatística descritiva dos pares. Não supõe execuções independentes."""
from pathlib import Path
from statistics import median
import csv,json,sys
root=Path(sys.argv[1])
def read(name):
    with (root/name).open() as f: return list(csv.DictReader(f))
ds,sw=read('diferencas.csv'),read('trocas.csv')
def stats(rows,key):
    xs=[int(r[key]) for r in rows if r[key]]
    if not xs: return None
    return {'n':len(xs),'min':min(xs),'median':median(xs),'max':max(xs)}
def summary(case):
    pairs=[r for r in ds if r['case']==case or case=='total']
    rows=[r for r in sw if r['case']==case or case=='total']
    d={k:stats(pairs,k) for k in ('c30','c31','delta','drop_difference')}
    d['n_slower']=sum(int(r['delta'])>0 for r in pairs)
    for order in ('ACCA','CAAC'):
        d[order]=stats([r for r in pairs if r['order']==order],'delta')
    for version in ('C30','C31'):
        leg=[r for r in rows if r['version']==version]
        if len(leg)!=len(pairs): raise ValueError(case)
        d[version]={k:stats(leg,k) for k in ('player_seen_ms','video_ms','audio_ms','first_frame_ms','audio_clock_ms',
            'joint_ms','position_delta_ms','tick_lag_ms','drop_peak','segment_gets')}
        d[version]['verified']=sum(r['verified']=='True' for r in leg)
        d[version]['visual_samples']=sum(bool(r['marker_delta_ms']) for r in leg)
    return d
print(json.dumps({c:summary(c) for c in ('ab-delayed','joint-healthy','ab-shared','total')},indent=2))
