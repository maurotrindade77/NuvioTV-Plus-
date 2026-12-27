"""Valida marcadores do temporizador depois das quatro configurações de tela."""
from pathlib import Path
import json
import sys
from revisoes import revisions

def check(ok, reason):
    if not ok:
        raise ValueError(reason)

root = Path(sys.argv[1])
_, revision, run = revisions(root)
result = dict(revision=revision, run=run, headers=[], timers=[])
for edition in ('A','C'):
    name = 'repair-'+edition+'-long'
    base = root/('tcl-'+name)/name
    if edition == 'C':
        check((base/'revision.txt').read_text().strip() == revision, name)
    for size in ('1080','720'):
        for factor in ('1.0','1.25'):
            trial = f'header-{size}-{factor}-{edition}'
            check('OK (1 test)' in (base/(trial+'.txt')).read_text(), trial)
            for mode in ('ready','search'):
                check((base/(trial+'-'+mode+'.png')).read_bytes().startswith(b'\x89PNG\r\n\x1a\n'), trial)
            result['headers'].append(trial)

for scale in ('0','0.5','1'):
    path = base/('timer-'+scale)
    check('OK (1 test)' in (base/(path.name+'.txt')).read_text(), scale)
    queue = json.loads((path/'broadcasts.json').read_text())
    case = json.loads((path/'restart.json').read_text())
    check(queue['idle'] and 0 <= queue['elapsed_ms'] <= 60000, scale)
    check(case['same_boot'] and case['announced'] and case['passed'] and case['exit_reason']=='NONE', scale)
    check(not {'anr','native'}.intersection(case['incidents']), scale)
    events = case['events_ms_pid']
    start, = [t for t,_,e in events if e=='START']
    end, = [t for t,_,e in events if e=='END']
    pid, = [pid for t,pid,e in events if e=='TEST' and start<t<end]
    check(not any(e=='am_anr' and p==pid and start<t<end for t,p,e in events), scale)
    result['timers'].append(dict(scale=scale, pid=pid, idle_ms=queue['elapsed_ms'],
                                test_ms=end-start, incidents=case['incidents']))
print(json.dumps(result,indent=2))
