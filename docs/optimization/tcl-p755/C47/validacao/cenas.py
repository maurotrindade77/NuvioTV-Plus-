"""Recalcula as trocas sintéticas com os artefatos do laboratório C47 extraídos."""
import re,sys,csv
from pathlib import Path
from statistics import median
from collections import Counter
from revisoes import revisions, BASE
TREE, CANDIDATE, WORKFLOW = revisions(sys.argv[1])
root=Path(sys.argv[1])
out=Path(sys.argv[2])
def events(s,key):
    return [dict(re.findall(r'(\w+)=(\S+)',l)) for l in re.findall(r'\b'+key+r'=[^\n]+',s)]
def frame(v): return int(v['visual'])*1001/24
def stamp(v): return int(v['t'])
def collect(s,source,leg,version,repeat):
    mode=s.split()[0]
    switches=events(s,'sportSwitch')
    ticks=events(s,'sportTick')
    gets=events(s,'sportGet')
    visuals=events(s,'visual')
    result,=events(s,'sportResult')
    assert result['fatals']=='0' and result['terminal']=='false'
    for n,cmd in enumerate(switches):
        t=int(cmd['sportSwitch'])
        end=int(switches[n+1]['sportSwitch']) if n+1<len(switches) else int(result['t'])
        joint=next(b for b in events(s,'sportBoth') if t<int(b['sportBoth'])<end)
        ready=int(joint['sportBoth'])
        pre=[v for v in visuals if stamp(v)<=t][-1]
        shots=[v for v in visuals if t<stamp(v)<end and v['id']==joint['id']]
        assert pre and shots
        active=[v for v in shots if stamp(v)>=ready]
        post=active[0]
        tick=next(u for u in ticks if u['playing']=='true' and u['id']==joint['id'] and ready<=int(u['sportTick'])<end)
        start=int(tick['seq'])*int(tick['step'])*3003
        extent=150150 if tick['step']=='5' else 90090 if mode in ('ab-shared','ab-prior') else 60060
        orig=int(cmd['absolute'])
        old=int(cmd['old'])
        old_extent=60060 if cmd['toB']=='true' else 150150
        old_tail=old_extent-old
        defpos=int(tick['default'])
        segment_target=int(tick['step'])*3000
        b_end=start+extent
        new_tail=b_end-orig
        assumed_default=start+defpos-orig
        cutoff=2*segment_target+1500
        first_later=next((stamp(v)-t for v in active if frame(v)>frame(pre)),None)
        after=[q for q in gets if t<int(q['sportGet'])<end]
        before=[q for q in gets if int(q['sportGet'])<t]
        first_get_A=int(before[0]['clip'])*3003
        # sportAction is relative to the attempt, sportSwitch to the session.
        # Bind by the interval in the log, never by subtracting different clocks.
        action_log=s.split('sportSwitch=')[n+1]
        matches=[q for q in events(action_log,'sportAction') if q.get('phase')=='hls_handoff']
        # Keep the original hls_handoff field. A period can resolve before
        # READY and publish only hls_choice without a second seek.
        choices=[q for q in events(action_log,'sportAction') if q.get('phase')=='hls_choice']
        if mode=='joint-healthy':
            assert cmd['applied']==cmd['proposed'] and start==int(cmd['newOrigin'])*3003
            assert tick['step']=='5' and extent==150150 and all(q['fail']=='false' for q in gets)
            assert int(after[0]['clip'])*3003==defpos+start
        yield dict(source=source,leg=leg,version=version,repeat=repeat,case=mode,hop=n+1,toB=cmd['toB'],
            action='|'.join(q['event'] for q in matches) or 'none_recorded',
            choice='|'.join(q['event'] for q in choices) or 'none_recorded',
            t=t,old=old,requested=cmd['proposed'],old_start=orig-old,absolute=orig,old_tail=old_tail,
            new_start=start,extent=extent,default=defpos,new_end=b_end,edge_delta=new_tail-old_tail,
            equivalent=orig-start,equiv_tail=new_tail,safe_min=cutoff,
            default_tail=extent-defpos,default_jump=assumed_default,copy_old_jump=start+old-orig,
            same_distance_jump=new_tail-old_tail,best_safe_exact_jump=min(0,new_tail-cutoff),
            first_A=first_get_A,first_B=int(after[0]['clip'])*3003,
            b_asks_before_joint=sum(int(q['sportGet'])<=ready for q in after),
            first_refresh=next((int(q['sportApplied'])-t for q in events(s,'sportApplied') if t<int(q['sportApplied'])<end and int(q['seq'])*int(q['step'])*3003>start),None),
            joint=ready-t,pre_age=t-stamp(pre),post_age=stamp(post)-ready,
            cmd_jump=round(frame(post)-orig,2),visual_jump=round(frame(post)-frame(pre),2),
            first_surface=stamp(shots[0])-t,first_surface_jump=round(frame(shots[0])-frame(pre),2),
            past=first_later,observed=end-t,fail_gets=sum(q['fail']=='true' for q in gets))
data=[]
paired_only=root.name=="segunda"
control=root.parent/'primeira' if root.name=='auditoria' else root
reference=(control/"tcl-repair-A/repair-A/timeline.sha256").read_bytes()
def read(lab,run,version):
    folder=root/('tcl-repair-'+lab)/('repair-'+run)
    expected={'C47':CANDIDATE,'C46':BASE}[version]
    assert (folder/'revision.txt').read_text().strip()==expected
    assert (folder/'timeline.sha256').read_bytes()==reference
    assert 'OK (1 test)' in (folder/'full/instrument.txt').read_text()
    return (folder/'full/observations.txt').read_text().split('sportCase=')[1:]
def audit():
    checks=[]
    for tag,version in [('A','C46'),('C','C47')]:
        for i,s in enumerate(read(tag+'-audit',tag+'-audit',version)):
            if 'sportSwitch=' not in s:continue
            row,=collect(s,'audit',0,version,i)
            tail=s.split('sportSwitch=',1)[1]
            choices=[e for e in events(tail,'sportAction') if e.get('phase')=='hls_choice']
            row['reverse']='|'.join(e.get('reverse','-') for e in choices)
            row['open']='|'.join(e.get('open','-') for e in choices)
            row['natural']='|'.join(e.get('natural','-') for e in choices)
            row['get55_to_59_ms']=None
            if row['case']=='ba-proof':
                gets=[e for e in events(tail,'sportGet') if e['step']=='1' and e['fail']=='false']
                starts=[next((int(e['sportGet']) for e in gets if int(e['clip'])==n),None) for n in range(55,60)]
                if None not in starts:row['get55_to_59_ms']=starts[-1]-starts[0]
                print(version,row['action'],row['reverse'],row['open'],row['visual_jump'],starts)
            checks.append(row)
    assert len(checks)==10 and Counter(x['case'] for x in checks)=={'ab-prior':6,'ba-proof':2,'ba-clock':2}
    with (out/('retorno1.csv' if root.name=='primeira' else 'retorno2.csv')).open('w') as f:
        writer=csv.DictWriter(f,fieldnames=checks[0].keys(),lineterminator='\n')
        writer.writeheader()
        writer.writerows(checks)
if not paired_only:
    audit()
    if root.name=='auditoria':sys.exit(0)
for order in ('ACCA','CAAC'):
    for leg,tag in enumerate(order):
        version='C47' if tag=='C' else 'C46'
        blocks=read(order,tag+'-p'+str(leg),version)
        assert [s.split()[0] for s in blocks]==['ab-delayed','joint-healthy','ab-shared']*3
        for i,s in enumerate(blocks): data.extend(collect(s,order,leg,version,i//3))
for tag,version in ([] if paired_only else [('A','C46'),('C','C47')]):
    for extra in ['-long','-audit','']:
        for i,s in enumerate(read(tag+extra,tag+extra,version)):
            if not extra and s.split()[0] not in ('joint-healthy','ab-prior'):continue
            if 'sportSwitch=' in s:data.extend(collect(s,extra[1:] or 'single',0,version,i))
assert len(data)==(72 if paired_only else 98)
for edition in ('C46','C47'):
    assert {x["toB"] for x in data if x["version"]==edition}==({"true"} if paired_only else {"true","false"})
with (out/('replica.csv' if paired_only else 'cenas.csv')).open('w') as f:
    w=csv.DictWriter(f,fieldnames=data[0].keys(),lineterminator='\n');w.writeheader();w.writerows(data)
print(len(data),Counter(x['source'] for x in data))
for version in ['C46','C47']:
    for mode in ['joint-healthy','ab-delayed','ab-shared','ab-prior']:
        if paired_only and mode=='ab-prior':continue
        rows=[x for x in data if x['version']==version and x['case']==mode and (x['source'] in ('ACCA','CAAC') or mode=='ab-prior')]
        assert len(rows)==(4 if mode=='ab-prior' else 12)
        print(version,mode,len(rows),Counter(x['action'] for x in rows))
        for key in ('joint cmd_jump visual_jump pre_age post_age first_surface_jump old_tail edge_delta equiv_tail default_jump copy_old_jump best_safe_exact_jump first_A first_B default_tail first_refresh b_asks_before_joint'.split() if mode=='joint-healthy' else ['joint','cmd_jump','visual_jump']):
            a=[x[key] for x in rows if x[key]!=None]
            if a:print(key,len(a),min(a),round(median(a),3),max(a))
    for x in data:
        if x['source']=='long' and x['version']==version: print(*(x[k] for k in 'case hop joint cmd_jump visual_jump past equiv_tail edge_delta default_jump'.split()))
