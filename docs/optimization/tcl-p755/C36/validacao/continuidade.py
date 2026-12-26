"""Mede recuos e avanços após a troca sem confundir o tempo de espera com a cena mostrada."""
import csv
import json
from pathlib import Path
from statistics import median
import sys
from qualidade import require, rows

def spread(samples):
    return dict(count=len(samples), low=min(samples), median=median(samples), high=max(samples),
                back_over_1s=sum(n < -1000 for n in samples), ahead_over_1s=sum(n > 1000 for n in samples))

root = Path(sys.argv[1])
folder = Path(sys.argv[2])
pairs = list(csv.DictReader((folder/'trocas.csv').open()))
output = {}
for tag, edition in [('A','C35'), ('C','C36')]:
    summary = {}
    for test in ('ab-delayed', 'ab-shared', 'joint-healthy'):
        series = [s for s in pairs if s['case']==test and s['version']==edition]
        require(len(series)==12, (test,edition))
        values = {key:spread([float(s[key]) for s in series if s[key]]) for key in
                    ('position_delta_ms','marker_delta_ms','marker_lag_ms','tick_lag_ms')}
        summary[test] = dict(verified=sum(s['verified']=='True' for s in series), **values)
    name = 'repair-'+tag
    raw = (root/('tcl-'+name)/name/'full/observations.txt').read_text()
    prior, = [s for s in raw.split('sportCase=')[1:] if s.startswith('ab-prior ')]
    switch, = rows(prior,'sportSwitch')
    action = [s['event'] for s in rows(prior,'sportAction') if s['phase']=='hls_handoff']
    t = int(switch['sportSwitch'])
    both = next(b for b in rows(prior,'sportBoth') if int(b['sportBoth'])>t)
    start = int(both['sportBoth'])
    visual = next(v for v in rows(prior,'visual') if int(v['t'])>=start and v['id']==both['id'])
    tick = next(r for r in rows(prior,'sportTick') if r['playing']=='true' and r['id']==both['id'] and int(r['sportTick'])>=start)
    original = int(switch['absolute'])
    summary['ab-prior'] = dict(actions=action, original_ms=original, wait_ms=start-t,
        marker_delta_ms=round(int(visual['visual'])*1001/24-original,2), marker_lag_ms=int(visual['t'])-start,
        position_delta_ms=int(tick['seq'])*int(tick['step'])*3003+int(tick['pos'])-original,
        tick_lag_ms=int(tick['sportTick'])-start,
        requested_after_switch=[int(s['clip']) for s in rows(prior,'sportGet') if int(s['sportGet'])>=t])
    output[edition]=summary
print(json.dumps(output,indent=2))
