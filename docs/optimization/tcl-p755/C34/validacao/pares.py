"""Controles contrabalançados de Android TV. Só processa mídia sintética."""
from pathlib import Path
import csv,re,sys
from statistics import median
from collections import defaultdict
root=Path(sys.argv[1])
out=Path(sys.argv[2])
versions={'A':('C33','924862259cbc9067171d8e2bfb4757ed54a09331',1118),
          'C':('C34',('7058ab7459c5627245b5a51700e31c563112e90b' if '--initial' in sys.argv else '32223f1a7953a63cfab6dc95e96215c6529a0a36'),1119)}
def need(condition, reason):
    if not condition: raise ValueError(reason)
def rows(chunk, name):
    return [dict(re.findall(r'(\w+)=([^\s]+)',v)) for v in re.findall(r'\b'+name+'=[^\n]+',chunk)]
def write(name,data):
    with (out/name).open('w') as f:
        csvout=csv.DictWriter(f,data[0].keys(),lineterminator='\n')
        csvout.writeheader()
        csvout.writerows(data)
def analyze(chunk):
    name=chunk.split()[0]
    result,=rows(chunk,'sportResult')
    post,=rows(chunk,'sportPost')
    switch,=rows(chunk,'sportSwitch')
    t=int(switch['sportSwitch'])
    after=next(r for r in rows(chunk,'sportBoth') if int(r['sportBoth'])>t)
    joint=int(after['sportBoth'])
    # sportResult is read BEFORE stopAndRelease. Keep the strict check by default.
    # Descriptive mode also reports mismatches so they can be investigated separately.
    gets=rows(chunk,'sportGet')
    need(int(post['requests'])==len(gets),name+' transport count')
    snapshot=int(result['requests'])
    need(0<=snapshot<=len(gets),name+' snapshot count')
    if '--describe' not in sys.argv:
        need(snapshot==len(gets),name+' segments after snapshot')
    extra=gets[snapshot:]
    removal=next((int(x['sportSeek']) for x in rows(chunk,'sportSeek')
                  if x.get('reason')=='4' and int(x['sportSeek'])>=int(result['t'])),None)
    if extra:
        print('DIFFERENCE',order,leg,i,name,snapshot,len(gets),extra,removal)

    need(result['fatals']=='0' and result['terminal']=='false' and result['did']=='true',name+' failure')
    need(int(result['last'])>joint,name+' no sustained progress')
    ticks=rows(chunk,'sportTick')
    playing=[x for x in ticks if x['playing']=='true' and x['id']==after['id'] and int(x['sportTick'])>=joint]
    need(playing and all(x['resolution']=='1920x1080' and x['speed']=='1.0' for x in playing),name+' format')
    tick=playing[0]
    frame=next((x for x in rows(chunk,'visual') if int(x['t'])>=joint and x['id']==after['id']),None)
    absolute=int(switch['absolute'])
    def stage(label, kind=None):
        return next((int(r[label])-t for r in rows(chunk,label) if int(r[label])>t and
            (kind is None or r['kind']==kind)),None)
    def offset(row):
        return int(row['seq'])*int(row['step'])*3003+int(row['pos'])-absolute
    verified=any(v['phase']=='hls_handoff' and v['event']=='verified' for v in rows(chunk,'sportAction'))
    return dict(case=name,command_ms=t,player_seen_ms=stage('sportPlayer'),video_ms=stage('sportDecoder','video'),
        audio_ms=stage('sportDecoder','audio'),first_frame_ms=stage('sportFrame'),audio_clock_ms=stage('sportClock'),
        joint_ms=joint-t,verified=verified,position_delta_ms=offset(tick),tick_lag_ms=int(tick['sportTick'])-joint,
        marker_delta_ms=round(int(frame['visual'])*1001/24-absolute,2) if frame else None,
        marker_lag_ms=int(frame['t'])-joint if frame else None,
        drop_peak=max(int(x['drop']) for x in playing if x['drop'].isdigit()),segment_gets=int(post['requests']),
        snapshot_gets=snapshot,extra_gets=len(extra),snapshot_ms=int(result['t']),
        last_get_ms=int(gets[-1]['sportGet']),last_clip=int(gets[-1]['clip']),
        previous_clip=int(gets[-2]['clip']) if len(gets)>1 else None,removal_ms=removal)
items=[]
paired=defaultdict(dict)
orders=['ACCA','CAAC']
tree=('3492cdc3265437c6065e4a761f228df80afb1b57' if '--initial' in sys.argv else '4bf8a89c0fd162c59217050649f20c031c7f183b')
for order in orders:
    lab=root/('tcl-repair-'+order)
    need((lab/'tree.txt').read_text().strip()==tree,'tree')
    for leg,edition in enumerate(order):
        version,revision,code=versions[edition]
        prefix=f'repair-{edition}-p{leg}'
        path=lab/prefix
        need((path/'revision.txt').read_text().strip()==revision,prefix)
        need((path/'timeline.sha256').read_bytes()==(root/'tcl-repair-C/repair-C/timeline.sha256').read_bytes(),'media')
        for part in ('check','full'):
            install=(path/part/'installation.txt').read_text()
            need(f'code={code} ' in install and 'abi=x86_64 sdk=36' in install and
                 'enabled=true persisted=true' in install,prefix+' apk')
            need('OK (1 test)' in (path/part/'instrument.txt').read_text(),prefix+' run')
        cases=(path/'full/observations.txt').read_text().split('sportCase=')[1:]
        need([s.split()[0] for s in cases]==['ab-delayed','joint-healthy','ab-shared']*3,prefix+' entries')
        for i,chunk in enumerate(cases):
            data=analyze(chunk)
            items.append(dict(order=order,leg=leg,version=version,repeat=i//3,**data))
            paired[(order,leg//2,i//3,data['case'])][version]=data
need(len(items)==36*len(orders) and len(paired)==18*len(orders),'totals')
deltas=[]
for (order,pair,iteration,name),vs in paired.items():
    a,b=vs['C33'],vs['C34']
    deltas.append(dict(order=order,pair=pair,repeat=iteration,case=name,
        c33=a['joint_ms'],c34=b['joint_ms'],delta=b['joint_ms']-a['joint_ms'],
        drop_difference=b['drop_peak']-a['drop_peak']))
write('trocas.csv',items)
write('diferencas.csv',deltas)
for name in ('ab-delayed','joint-healthy','ab-shared','all'):
    series=[r for r in deltas if name=='all' or name==r['case']]
    for k in ('c33','c34','delta','drop_difference'):
        seq=[r[k] for r in series]
        print(name,k,len(seq),min(seq),median(seq),max(seq),sum(x>0 for x in seq))
