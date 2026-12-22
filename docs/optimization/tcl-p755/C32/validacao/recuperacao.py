"""Simulações de bancada. Não executa I/O de mídia nem altera o coordenador."""
import json
import sys
from pathlib import Path
from qualidade import rows, require


def schedule(fatal, deadline, events, *, same=True, eligible=True, server_ms=0):
    # Synthetic publisher identifies the object and route. Never use sequence
    # numbers as cross-source identity or as permission to skip a scene.
    floor = fatal + server_ms
    expiry = max(deadline, floor)
    if not same or not eligible:
        return expiry
    for at, changed, successor, valid in events:
        if fatal < at < expiry and changed and successor and valid:
            return max(floor, at)
    return expiry


def negative_controls():
    changed = [(3000, True, True, True)]
    default = (1000, 16000)
    require(schedule(*default, changed) == 3000, 'observed')
    require(schedule(*default, []) == 16000, 'idle')
    for flags in [(False,True,True), (True,False,True), (True,True,False)]:
        require(schedule(*default, [(3000,*flags)]) == 16000, flags)
    for kwargs in [dict(same=False), dict(eligible=False)]:
        require(schedule(*default, changed, **kwargs) == 16000, kwargs)
    for floor in (0, 3000, 15000, 30000):
        require(schedule(*default, changed, server_ms=floor) == max(1000+floor,3000), floor)
    require(schedule(*default, [(999, True, True, True), (17000,True,True,True)]) == 16000, 'expired')


def jitter():
    # Counterfactual using phase at the C31 test publisher. A miss could spend
    # the next 30 s budget. No subtraction here is a measured playback gain.
    out = {}
    for name, fatal, forecast, nominal, actual in [
            ('persistent',71364,75851,75075,86387), ('hole-absent',71582,75999,75075,86607)]:
        tests = []
        for delay in (0,500,1000,3000,12000,16000,30030,None):
            release = nominal + delay if delay is not None else None
            early_ok = release is not None and forecast >= release
            control_ok = release is not None and actual >= release
            tests.append(dict(extra_ms=delay, phase_successor=early_ok, control_successor=control_ok,
                              risk_next_30s_ms=forecast+30000-actual if not early_ok and control_ok else None))
        require(tests[2]['risk_next_30s_ms'] > 0, name)
        out[name] = dict(predicted_wait_ms=forecast-fatal, margin_ms=forecast-nominal, tests=tests)
    return out


def assessment(chunk):
    name = chunk.split()[0]
    ft = [int(x['sportFatal']) for x in rows(chunk,'sportFatal')]
    requests = rows(chunk, 'sportGet')
    errors = rows(chunk, 'sport404')
    both = [int(x['sportBoth']) for x in rows(chunk, 'sportBoth')]
    lookup = [q for q in requests if errors and q['clip'] == errors[0]['clip']]
    out = dict(fatals=len(ft), segment_gets=len(requests), failures=len(errors),
               same_clip_gets=len(lookup), fourth_returns=len(lookup)>=4 and lookup[3]['fail']=='false')
    if ft:
        out['first_fatal_to_progress_ms'] = next((t-ft[0] for t in both if t>ft[0]), None)
    if len(ft) < 3:
        return out
    t = ft[2]
    end = t+15000
    # Report an upper bound even on a trace with an unknown incident identity.
    # No applied playlist in the interval rules out any useful publication.
    def inside(key):
        return [r for r in rows(chunk,key) if t<int(r[key])<end]
    applied = inside('sportApplied')
    completed = inside('sportManifest')
    missed = [q for q in requests if int(q['sportGet'])<t and q['fail']=='true']
    seq = [(x['clip'],x['route'],x['step']) for x in missed[-3:]]
    same = len(seq)==3 and len(set(seq))==1 and name in ('persistent','hole-absent')
    next_get = next((q for q in requests if int(q['sportGet'])>t),None)
    point = next((q for q in rows(chunk,'sportApplied') if int(q['sportApplied'])>t and q['clip']!='null'),None)
    clip = int(missed[-1]['clip']) if missed else -1
    # Synthetic B publishes immutable groups of five. Track the last applied
    # sequence, not the server clock. Only B in this controlled pair is eligible.
    history = [x for x in rows(chunk,'sportApplied') if int(x['sportApplied'])<=t and x['step']=='5']
    seq_before = int(history[-1]['seq']) if history else None
    ticks = [x for x in rows(chunk, 'sportTick') if ft[0]<=int(x['sportTick'])<end]
    stable = bool(ticks) and len({x['network'] for x in ticks}) == 1
    uninterrupted = not any(rows(chunk,k) for k in ('sportCommand','sportSwitch','sportManual'))
    events = [(int(x['sportApplied']), seq_before is not None and int(x['seq'])>seq_before,
               x['clip']==str(clip+5), x['step']=='5' and int(x['default'])>=0) for x in applied]
    eligible = stable and uninterrupted and bool(history) and history[-1]['clip']==str(clip)
    out.update(observed_before_deadline=len(applied), completed_before_deadline=len(completed),
               upper_bound_opportunities=sum(x['clip']==str(clip+5) for x in applied),
               same_lab_object=same, stable=stable, eligible=eligible,
               shadow_wait_ms=schedule(t,end,events,same=same,eligible=eligible)-t,
               actual_first_clip=int(next_get['clip']) if next_get else None,
               actual_wait_ms=int(next_get['sportGet'])-t if next_get else None,
               applied_default_clip=point['clip'] if point else None,
               applied_at_ms=int(point['sportApplied'])-t if point else None)
    return out


if __name__ == '__main__':
    negative_controls()
    result = dict(c31_phase_model=jitter())
    if len(sys.argv)>1:
        for path in sorted(Path(sys.argv[1]).glob('tcl-repair-*/repair-*/full/observations.txt')):
            if '-p' in path.parts[-3]:
                continue
            output = {}
            for chunk in path.read_text().split('sportCase=')[1:]:
                name = chunk.split()[0]
                if name.startswith('hole-') or name in ('persistent', 'late', 'single'):
                    key = ':'.join([name,chunk.split()[1].split('=')[1]])
                    output[key] = assessment(chunk)
            result[path.parts[-3]]=output
    print(json.dumps(result, indent=2))
