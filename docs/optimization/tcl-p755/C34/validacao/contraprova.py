"""Segunda execução com a mesma mídia e 110 s de observação nas falhas."""
import json
from pathlib import Path
import sys
from qualidade import review, require, rows
from recuperacao import failure_trace

root = Path(sys.argv[1])
expected = (root/'tcl-repair-C/repair-C/timeline.sha256').read_bytes()
out = {}
versions = {'A':('924862259cbc9067171d8e2bfb4757ed54a09331',1118),
            'C':(('4ebacf31f9e733b1180a0997fa3643d72c9df25a' if '--initial' in sys.argv else '32223f1a7953a63cfab6dc95e96215c6529a0a36'),1119)}
for edition,(revision,code) in versions.items():
    name = 'repair-'+edition+'-audit'
    artifact = root/('tcl-'+name)
    path = artifact/name
    require((artifact/'tree.txt').read_text().strip()==('82079312315f4ffa4aa1ddb216d73c081e8b74cc' if '--initial' in sys.argv else '4bf8a89c0fd162c59217050649f20c031c7f183b'), name)
    require((path/'revision.txt').read_text().strip()==revision, name)
    require((path/'timeline.sha256').read_bytes()==expected,'media')
    for step in ('check','full'):
        ins = (path/step/'installation.txt').read_text()
        require(f'code={code} ' in ins and 'abi=x86_64 sdk=36' in ins and 'enabled=true persisted=true' in ins, name)
        require('OK (1 test)' in (path/step/'instrument.txt').read_text(),name)
    data = (path/'full/observations.txt').read_text().split('sportCase=')[1:]
    require([s.split()[0] for s in data]==['hole-exhausted','hole-fifth']+['ab-prior']*3+['hole-exhausted'], name)
    results = []
    for block in data:
        case = block.split()[0]
        result, = rows(block,'sportResult')
        post, = rows(block,'sportPost')
        require(result['terminal']=='false',case)
        gets = rows(block,'sportGet')
        require(int(post['requests'])==len(gets),case)
        info = dict(case=case, quality=review(block), after_snapshot=len(gets)-int(result['requests']))
        if case.startswith('hole-'):
            trace = failure_trace(block)
            fatal = trace['timeline'][-1]
            require(int(result['elapsed'])>=110000 and trace['resumed_after_last_failure'],case)
            require(trace['end_ms'] - trace['last_progress_ms'] < 5000 and
                    trace['last_progress_ms'] - fatal['fatal_ms'] >= 5000 and fatal['joint_after_ms'] is not None,case)
            info.update(trace)
            info['miss_series'] = [dict(ordinal=int(t['ordinal']),failed=t['fail']=='true')
                                   for t in rows(block,'holeAt')]
            require(info['miss_series'], case)
        else:
            switch, = rows(block,'sportSwitch')
            t, old = int(switch['sportSwitch']), int(switch['absolute'])
            pair = next(b for b in rows(block,'sportBoth') if int(b['sportBoth'])>t)
            start = int(pair['sportBoth'])
            tick = next(r for r in rows(block,'sportTick') if r['playing']=='true' and r['id']==pair['id'] and int(r['sportTick'])>=start)
            frames = [v for v in rows(block,'visual') if int(v['t'])>=start and v['id']==pair['id']]
            require(int(result['last'])>start and int(result['fatals'])==0, case)
            info.update(original_ms=old, wait_ms=start-t, requests=len(gets),
                actions=[s['event'] for s in rows(block,'sportAction') if s['phase']=='hls_handoff'],
                position_delta_ms=int(tick['seq'])*int(tick['step'])*3003+int(tick['pos'])-old,
                marker_delta_ms=round(int(frames[0]['visual'])*1001/24-old,2) if frames else None)
        results.append(info)
    out['C33' if edition=='A' else 'C34'] = dict(revision=revision,results=results)
print(json.dumps(out, indent=2))
