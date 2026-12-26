"""Read real switch and failure events independently of the controller. Durations in ms."""
from pathlib import Path
from qualidade import rows, require
import json, sys, re

def failure_trace(block):
    result, = rows(block, 'sportResult')
    fatal = [int(q['sportFatal']) for q in rows(block,'sportFatal')]
    errors = rows(block,'sport404')
    requests = rows(block,'sportGet')
    waits = [int(x) for x in re.findall(r'sportAction=.*?phase=network_recovery event=waiting .*?delayMs=(\d+)',block)]
    require(len(fatal)==int(result['fatals']), 'fatal count')
    changed = [int(q['sportList']) for q in rows(block,'sportList')]
    points = rows(block,'sportApplied')
    out=[]
    for t in fatal:
        next_request=next((r for r in requests if int(r['sportGet'])>t),None)
        last=next((r for r in reversed(points) if int(r['sportApplied'])<=t),None)
        next_play=next((int(r['sportBoth']) for r in rows(block,'sportBoth') if int(r['sportBoth'])>t),None)
        out.append(dict(fatal_ms=t, previous_default_clip=last and last['clip'],
            next_request_ms=next_request and int(next_request['sportGet'])-t,
            next_clip=next_request and int(next_request['clip']),joint_after_ms=next_play and next_play-t,
            next_new_list_ms=next((v-t for v in changed if v>t),None)))
    same = [r for r in requests if errors and r['clip']==errors[0]['clip']]
    # worstGap only covers gaps between consecutive progress samples.
    end = int(result['t'])
    last = int(result['last'])
    pending = bool(fatal and last <= fatal[-1])
    return dict(worst_completed_gap_ms=int(result['worstGap']),terminal=result['terminal'], requests=len(requests),
        end_ms=end, last_progress_ms=last, resumed_after_last_failure=(not pending if fatal else None),
        unfinished_gap_lower_bound_ms=(end-last if pending else None),
        errors=len(errors), failed_clip_requests=len(same), declared_waits_ms=waits, timeline=out,
        fourth_returns=len(same)>=4 and same[3]['fail']=='false',attempt_changes=int(result['attemptsChanged']))

def counterfactual():
    # No request costs or extra waits. Q is availability of the old object, S is
    # the time at which the default becomes a successor after the second failure.
    def finish(q,s,attempts):
        return next((t for t in attempts if t>=min(q,s)),None)
    result=[]
    # A 15 s target. Assume the same object/window up to availability, no directive,
    # zero transport cost and the fourth backoff on a still unchanged default.
    for q,s in ((4000,11000),(9000,11000),(18000,11000),(30000,16000),(30000,25000)):
        old=finish(q,s,[5000,20000,50000])
        first=finish(q,s,[15000,20000,50000])
        final=finish(q,s,[5000,15000,50000])
        result.append(dict(object_ms=q,successor_ms=s,c33_ms=old,prototype_ms=first,c34_ms=final))
    require(result[0]['prototype_ms']-result[0]['c33_ms']==10000,'early return cost')
    require(result[0]['c34_ms']==result[0]['c33_ms']==5000,'early recovery preserved')
    require(result[1]['c34_ms']-result[1]['c33_ms']==-5000,'persistent')
    require(result[3]['c34_ms']-result[3]['c33_ms']==30000,'late publication risk')
    require(result[4]['c34_ms']==result[4]['c33_ms']==50000,'unchanged window')
    return result

if __name__=="__main__":
    root=Path(sys.argv[1])
    output={'synthetic_fixed_window_no_io_costs': counterfactual()}
    for code,version in [('A','C35'),('C','C36')]:
        for suffix in ('','-long'):
            folder='repair-'+code+suffix
            path=root/('tcl-'+folder)/folder/'full/observations.txt'
            items={}
            for block in path.read_text().split('sportCase=')[1:]:
                case=block.split()[0]
                if case in ('persistent','single','late','ab-delayed-late','movie','series') or case.startswith('hole-'):
                    key=case+':'+block.split()[1].split('=')[1]
                    items[key]=failure_trace(block)
            output[version+suffix]=items
    print(json.dumps(output,indent=2))
