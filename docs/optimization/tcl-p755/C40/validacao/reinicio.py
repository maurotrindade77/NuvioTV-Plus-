"""Recalcula tempos no PID da instrumentação. Informe a pasta de artefatos e a revisão."""
from pathlib import Path
import json
import sys


def measure(path, revision):
    if (path/'revision.txt').read_text().strip() != revision:
        raise ValueError(path)
    queue = json.loads((path/'broadcasts.json').read_text())
    data = json.loads((path/'restart.json').read_text())
    events = data['events_ms_pid']
    begin, = [t for t,_,e in events if e=='START']
    end, = [t for t,_,e in events if e=='END']
    proc, = [pid for t,pid,e in events if begin<t<end and e=='am_proc_start']
    steps = ['am_proc_start','am_proc_bound','ATTACH','LISTENER','CREATE','BUDGET','APP','TEST']
    same = [(e,t-begin) for t,pid,e in events if begin<t<end and pid==proc]
    if not (data['passed'] and data['same_boot'] and data['announced'] and data['exit_reason']=='NONE'
            and queue['idle'] and 0 < queue['elapsed_ms'] <= 60000 and 'anr' not in data['incidents']
            and 'native' not in data['incidents'] and 'am_anr' not in dict(same)
            and [e for e,_ in same if e in steps]==steps):
        raise ValueError((path, data))
    times = {e:t for e,t in same if e in steps}
    return dict(case=path.parents[1].name, queue_ms=queue['elapsed_ms'], pid=proc,
                prior_app=sum(1 for t,pid,e in events if t<begin and e=='APP' and pid!=proc),
                phases_ms=times, bound_to_attach_ms=times['ATTACH']-times['am_proc_bound'],
                incidents=data['incidents'], exit_reason=data['exit_reason'])


results = [measure(p,sys.argv[2]) for p in sorted(Path(sys.argv[1]).glob('tcl-upgrade-*/upgrade/*-restart'))]
if len(results)!=6:
    raise ValueError('expected six completed migrations')
print(json.dumps(results,indent=2))
