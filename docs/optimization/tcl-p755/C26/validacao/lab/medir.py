"""Analyse Actions artifacts without accessing an Android device. Requires only Python 3.11."""
from pathlib import Path
import csv,json,hashlib,zipfile,re,sys
src=Path(sys.argv[1])
stage=sys.argv[2]
assert stage in ('display','repair')
out=src/'data'/stage
out.mkdir(exist_ok=True,parents=True)
source=(src/(stage+'-sha')).read_text().strip()
def parse(line):return dict(re.findall(r'(\w+)=([^ ]+)',line))
def save(name,table):
    with (out/name).open('w') as f:
        w=csv.DictWriter(f,list(table[0]),lineterminator='\n')
        w.writeheader();w.writerows(table)
def dt(a,b):return round((int(b)-int(a))*1001/24)
def stamp(a):return int(a['t'])
segments=[];scenes=[];flow=[];cases=[];installs=[];timebases=[];changes=[]
for suffix,version,code,revision in [
    ('A','C25','1110','15b5a2ed375a53c57e42431166d5c1747e0976ef'),
    ('C','C26','1111',source)]:
    lab=stage+'-'+suffix
    with zipfile.ZipFile(src/(stage+'-tcl-'+lab+'.zip')) as z:
        def read(k):return z.read(lab+'/'+k).decode().strip()
        assert read('revision.txt')==revision
        timebases.append(read('timeline.sha256'))
        for phase in ('check','full'):
            meta=parse(read(phase+'/installation.txt').splitlines()[0])
            assert meta['sdk']=='36' and meta['code']==code and meta['abi']=='x86_64'
            assert 'OK (1 test)' in read(phase+'/instrument.txt')
            installs.append(dict(versao=version,revisao=revision,**meta))
        data=read('full/observations.txt').splitlines()
    boundaries=[i for i,s in enumerate(data) if 'sportCase=' in s]+[len(data)]
    assert len(boundaries)==(7 if stage=="display" else 15)
    for start,end in zip(boundaries,boundaries[1:]):
        case=parse(data[start])
        label=case['sportCase']
        if case['policy']!='production': label+='-'+case['policy']
        head=dict(versao=version,caso=label)
        rows=[]
        for line in data[start:end]:
            m=re.search(r'(sport\w+|visual)=',line)
            if not m or m[1] not in {'visual','sportGet','sport404','sportTick','sportList','sportArm','sportFatal','sportAttempt','sportResult','sportSeek','sportSwitch','sportPlayer','sportTask','sportPost','sportBoth','sportManifest','sportAction','sportCommand','sportManual'}:continue
            info=line[m.start():].strip()
            rows.append(parse(info))
            flow.append(dict(**head,dado=info))
        def get(k):return [i for i in rows if k in i]
        res,=get('sportResult')
        if stage=='display' and label!='joint-healthy': assert int(res['injections'])==2
        pics=get('visual')
        ticks=get('sportTick')
        seeks=get('sportSeek')
        errors=get('sport404')
        fatals=get('sportFatal')
        assert int(res['fatals'])==len(fatals)
        attempts=get('sportAttempt')
        formats=sorted({i['resolution'] for i in ticks if i['playing']=='true'})
        metric={k:res[k] for k in 'elapsed worstGap bothMs errors fatals injections requests attemptsChanged terminal pictures faults'.split()}
        cases.append(dict(**head,**metric,http404=len(errors),resolucao=' '.join(formats)))
        for first,second in zip(pics,pics[1:]):
            d=dt(first['visual'],second['visual'])
            if first['id']!=second['id'] or abs(d-(stamp(second)-stamp(first)))>1500:
                changes.append(dict(**head,antes=first['visual'],depois=second['visual'],t1=stamp(first),t2=stamp(second),delta_ms=d,antes_id=first['id'],depois_id=second['id']))
        for i,event in enumerate(errors):
            t=int(event['sport404'])
            g=next((y for y in get('sportGet') if int(y['sportGet'])>t and y['clip']==event['clip']),None)
            # First fatal and next attempt after this response are chronological observations only.
            fatal=next((y for y in fatals if int(y['sportFatal'])>=t),None)
            first_fatal=int(fatal['sportFatal']) if fatal else 10**9
            refresh=next((y for y in get('sportList') if t<int(y['sportList'])<first_fatal and
                         int(event['clip']) in range(int(y['first']),int(y['last'])+1,5)),None)
            segments.append(dict(**head,n=i+1,t=t,clip=event['clip'],reserva=event['reserve'],
             mesmo_get_ms=int(g['sportGet'])-t if g else '',mesmo_ok=g['fail']=='false' if g else '',
             proxima_lista_ms=int(refresh['sportList'])-t if refresh else '',reserva_lista=refresh['reserve'] if refresh else '',
             proximo_fatal_ms=first_fatal-t if fatal else '',codigo=fatal['code'] if fatal else ''))
        if not get('sportSwitch'):continue
        sw,=get('sportSwitch')
        t=int(sw['sportSwitch'])
        before=[x for x in pics if stamp(x)<t][-1]
        post=[x for x in pics if stamp(x)>t and x['id']!=before['id']]
        assert post
        t0=stamp(post[0])
        prior=int(before['visual'])
        current=[x for x in ticks if t<int(x['sportTick'])<t+15000 and x['id']!=before['id']]
        minimum=min([int(i['total']) for i in current if i['playing']=='true'] or [-1])
        buffering=[x for x in current if x['state']=='2' and int(x['sportTick'])>t0]
        hold=int(next((i['sportTick'] for i in current if i['playing']=='true' and int(i['sportTick'])>int(buffering[0]['sportTick'])),0))-int(buffering[0]['sportTick']) if buffering else 0
        seeks_after=' '.join(i['to'] for i in seeks if i['reason']=='1' and t<int(i['sportSeek'])<t+15000)
        crossing=next((i for i in post if int(i['visual'])>prior),None)
        diffs={}
        for n in (0,3,5,10,15):
            v=next((i for i in post if stamp(i)>=t+n*1000),None)
            diffs[f'delta_{n}s']=dt(prior,v['visual']) if v else ''
            diffs[f'relogio_{n}s']=stamp(v)-t if v else ''
        observed_target=int(sw["newOrigin"])*3003+int(sw["target"])
        error_first=dt(0,post[0]["visual"])-observed_target
        scenes.append(dict(**head,erro_inicial_ms=error_first,delta_busca_ms=int(seeks_after.split()[0])-int(sw["target"]) if seeks_after else '',troca=t,origem=sw['old'],alvo_sintetico=sw['target'],proposta=sw['proposed'],
             aplicado_teste=sw['applied'],buscas=seeks_after,anterior=prior,inicial=post[0]['visual'],
             ate_ultrapassar_ms=stamp(crossing)-t if crossing else '',menor_reserva_15s=minimum,
             intervalo_buffering_apos_primeira_ms=hold if hold>=0 else '',**diffs))
assert timebases[0]==timebases[1]
for name,data in [('instalacoes',installs),('cenarios',cases),('cenas',scenes),('segmentos',segments),('transicoes',changes),('eventos',flow)]:save(name+'.csv',data)
print('cenarios',len(cases),'trocas',len(scenes),'eventos',len(flow))
