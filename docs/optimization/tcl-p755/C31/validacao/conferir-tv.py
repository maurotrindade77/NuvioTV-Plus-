"""Confere a origem das duas instalações e resume os ensaios de reprodução sintéticos."""
from pathlib import Path
import sys, csv, re

def check(ok, context):
    if not ok:
        raise ValueError(context)

def series(folder, name, rev, code):
    root = folder / ('tcl-'+name) / name
    check((root/'revision.txt').read_text().strip()==rev, name)
    for part in ['check','full']:
        check('OK (1 test)' in (root/part/'instrument.txt').read_text(), name)
        installed=(root/part/'installation.txt').read_text().splitlines()[0]
        check(f'code={code} ' in installed and 'abi=x86_64' in installed and 'sdk=36' in installed, name)
    data=(root/'full'/'observations.txt').read_text()
    cases={}
    for chunk in data.split('sportCase=')[1:]:
        match=re.match(r'([\w-]+) policy=(\w+) trial=',chunk)
        check(match, name)
        key=':'.join(match.groups())
        check(key not in cases, key)
        result,=re.findall(r'sportResult=([^\n]+)',chunk)
        fields=dict(re.findall(r'(\w+)=([^ ]+)',result))
        post,=re.findall(r'sportPost=[\w-]+ requests=(\d+)',chunk)
        check(post==fields['requests'], key+' requests after stop')
        players=len(re.findall(r'sportPlayer=\d+',chunk))
        both=[int(x) for x in re.findall(r'sportBoth=(\d+)',chunk)]
        first=int(fields['first404'])
        last=int(fields['last'])
        check(players>=1 and both and fields['terminal']=='false',key)
        if 'pause' not in key and 'hold' not in key:
            check(last>first,key+' last')
        ticks=re.findall('sportTick=.*?playing=true .*?resolution=([^ ]+) speed=([^ ]+)',chunk)
        formats=sorted(set(w+'@'+s for w,s in ticks))
        # Strict mode intentionally reports the missing format during the 404.
        # The descriptive table preserves this value as nullxnull, never as HD.
        if '--descrever' not in sys.argv:
            check(ticks and formats==['1920x1080@1.0'],key+' speed')
        else:
            check(ticks and '1920x1080@1.0' in formats and
                  all(f in ('1920x1080@1.0','nullxnull@1.0') for f in formats), key+' formats')
        check(len(re.findall(r'sportGet=\d+',chunk))==int(post),key+' count')
        fatal=[int(t) for t in re.findall(r'sportFatal=(\d+)',chunk)]
        check(len(fatal)==int(fields['fatals']),key+' failures')
        responses=len(re.findall(r'sport404=\d+',chunk))
        switch=re.search(r'sportSwitch=(\d+).*?absolute=(\d+)',chunk)
        lag=delta=None
        if switch:
            change,old=map(int,switch.groups())
            active=next(t for t in both if t>change)
            # The synthetic clock belongs only to the lab. Preserve the sampling lag.
            for tick in re.findall(r'sportTick=.*?playing=true .*',chunk):
                sample={k:int(v) for k,v in re.findall(r'(sportTick|seq|step|pos)=(-?\d+)',tick)}
                if sample['sportTick']<active or sample['seq']<0:
                    continue
                lag=sample['sportTick']-active
                delta=sample['seq']*sample['step']*3003+sample['pos']-old
                break
            check(delta is not None,key+' missing sample')
        after=next((t-fatal[0] for t in both if fatal and t>fatal[0]),None)
        cases[key] = dict(players=players, attempts_changed=int(fields['attemptsChanged']),
            fatals=int(fields['fatals']), segment_gets=int(post),responses_404=responses,
            worst_gap_ms=int(fields['worstGap']), first_fatal_to_pair_ms=after,
            command=fields['command'], switch_delta_ms=delta, switch_sample_lag_ms=lag,output=' '.join(formats))
    check(len(cases)==18,name)
    return (root/'timeline.sha256').read_bytes(),cases

if __name__=='__main__':
    folder=Path(sys.argv[1])
    a,old=series(folder,'repair-A','5580e290b41a2222047b56dd9cd063277508ed92',1115)
    b,new=series(folder,'repair-C','5f47775ae8820f883f46441ae9de8c21ee380075',1116)
    check(a==b and list(old)==list(new),'Different timelines or cases')
    writer=csv.writer(sys.stdout,lineterminator='\n')
    writer.writerow(['case','revision',*next(iter(old.values()))])
    for case in old:
        for label,rows in [('C30',old),('C31',new)]:
            writer.writerow([case,label,*rows[case].values()])
