"""Calcula os pares do laboratório a partir das observações saneadas. Não recorta outliers."""
import csv,gzip,math,re
from statistics import median
from collections import defaultdict
from pathlib import Path

root=Path(__file__).parent
def save(file,rows):
    if not rows:return
    with (root/file).open('w') as out:
        w=csv.DictWriter(out, list(dict.fromkeys(k for r in rows for k in r)),lineterminator='\n')
        w.writeheader();w.writerows(rows)
def measurements(values):
    n=len(values)
    center=median(values)
    return {'n':n, 'mediana':round(center,3),'dam':round(median(abs(v-center) for v in values),3),
        'min':round(min(values),3),'max':round(max(values),3),
        'p95':round(sorted(values)[math.ceil(n*.95)-1],3) if n>=20 else ''}
def number(row,key):
    try:return float(row[key])
    except (KeyError,ValueError,TypeError):return None

metrics=defaultdict(list)
def sample(name,edition,row,fields):
    for key in fields.split():
        value=number(row,key)
        if value is not None and (value>=0 or key in ['pssDelta','cpuDelta','offset','jump','gain','gap']):metrics[name,edition,key].append(value)
groups=defaultdict(list)
with gzip.open(root/'observacoes.csv.gz','rt') as src:
    for row in csv.DictReader(src):
        if row['etapa'] not in ('integrated','sport','segment','surface','patience','lag','clock','vodclock','joint','display'):continue
        key=(row['artefato'][4:],row['diretorio'])
        line=row['observacao']
        obj=dict(re.findall(r'(\w+)=(\[[^\]]*\]|[^\s]+)',line))
        groups[key].append((line,obj))
live=[]; long=[]; ranges=[]; windows=[]; sports=[]; signals=[]; lost=[]; seeks=[]; startFrames=[]; bind=[]; borders=[]; cmds=[]; summary=[]; choices=[]; nav=[]; sportAttempts=[]
for (lab,directory),log in groups.items():
    labels=re.findall(r'-(?:([ABCDXYZ]))(?:/|$)',directory)
    version=labels[-1] if labels else 'C' if lab in ('selector','android-fixtures') else '?'
    if lab in ('historical','historical21'):continue
    prefix=dict(lab=lab,diretorio=directory,versao=version)
    if lab.startswith(('film-','live-','clock-','vodclock-')):
        seq=[r for line,r in log if 'mainMs' in r and 'pssKiB' in r]
        if not seq:continue
        n=len(seq);a,b=seq[0],seq[-1]
        dt=(int(b['t'])-int(a['t']))/1000
        if dt<=0:continue
        pss=[int(row['pssKiB']) for row in seq]
        long.append(dict(**prefix,n=n,duracao_s=dt,cpu_ms_s=round((int(b['cpu'])-int(a['cpu']))/dt,3),
            pssKiB=median(pss),maxKiB=max(pss),deltaKiB=pss[-1]-pss[0],tendenciaKiB=median(pss[3*n//4:])-median(pss[:max(1,n//4)]),
            gc=int(b.get('gc',0))-int(a.get('gc',0)),descartes=int(b.get('cumulativeDrops',0)),
            descartes_min=round(int(b.get('cumulativeDrops',0))*60/dt,3),
            mainMedianaMs=median(int(row['mainMs']) for row in seq),mainMaxMs=max(int(row['mainMs']) for row in seq),
            formatos=','.join(sorted(set(r['video'] for r in seq))),tentativas=b['attempts']))
    readings=[];data=[];incident=None;cycle=0;faults=[]
    edge={}; entry=None; lastID=None; current=None
    for line,row in log:
        if line.startswith('patience code='):choices.append({**prefix,**row})
        if line.startswith(('navigation ','stats opened=','episode-')):nav.append({**prefix,**row})
        if line.startswith('edge='):edge=row
        if lab=='pairs' and line.startswith('loss='):borders.append({**prefix,**edge,**row})
        if line.startswith(('binding=', 'bindingEnd=')):bind.append({**prefix,**row})
        if line.startswith('command='):cmds.append({**prefix,**row})
        if line.startswith('condition='):
            scenario=row['condition'].removesuffix('-'+version)
            if scenario=='cold': scenario+='-primeira' if row['index']=='0' else '-demais'
            sample(scenario,version,row,'frame firstAudioMs ready elapsed stalls lost cpu pss dropped dns typed')
        if line.startswith(('parallelSeekMs=','rangeCase=')):
            ranges.append({**prefix,**row})
            if 'direct' in row:sample('range-direta-'+row['direct'],version,row,'parallelSeekMs requests')
        if line.startswith('selector='): sample('foco-'+row['selector'],version,row,'keyToDrawMs keyToIdleMs commits pssKiB slow')
        if line.startswith('fixed '):
            sample('segmento6',version,row,'errorMs switchMs videoMs audioMs bothMs durableMs gapMs reopens lookups')
        if line.startswith('mode='):
            if 'pssKiB' in row:readings.append(row)
            if 'playing' in row:data.append(row)
            if ' end elapsed=' in line:
                cycle+=1
                if len(readings)>1 and data:
                    first=readings[0];last=readings[-1]
                    dt=int(last['elapsed'])-int(first['elapsed'])
                    pss=[int(r['pssKiB']) for r in readings]
                    drops=0;prev=0
                    for r in data:
                        delta=int(number(r,'dropped') or 0)
                        drops+=delta-prev if delta>=prev else delta
                        prev=delta
                    if dt>0:
                        r={**prefix,'bloco':cycle,**row,'cpuPerS':round(1000*(int(last['cpuMs'])-int(first['cpuMs']))/dt,3),
                            'pssMedian':median(pss),'pssMax':max(pss),'pssDelta':pss[-1]-pss[0],'dropped':drops,
                            'dropsPerMin':round(drops*60000/int(row['elapsed']),3),'minAhead':min(int(v['ahead']) for v in data if number(v,'ahead') is not None)}
                        live.append(r)
                        sample(lab.split('-')[0]+'-'+row['mode'],version,r,'cpuPerS pssMedian pssDelta interruptedMs dropped dropsPerMin minAhead')
                readings=[];data=[]
        if line.startswith('case='):incident=row;faults=[];entry=None
        if line.startswith('result=') and incident:summary.append({**prefix,**incident,**row})
        if line.startswith('generation=') and incident:
            entry={**prefix,**incident,**row,'imagem':'ausente'}
            startFrames.append(entry)
        if line.startswith('picture=') and entry and entry['imagem']=='ausente' and row['attempt']==entry['attempt']:
            entry.update(imagem=row['picture'],anterior=row['last'],primeira_ms=row['t'],anterior_ms=row['lastAt'])
            if int(row['last'])>=0:
                entry.update(intervalo_ms=int(row['t'])-int(row['lastAt']),delta_id_ms=round((int(row['picture'])-int(row['last']))*1001/24,2))
        if line.startswith('pictureBeyond=') and entry and row['attempt']==entry['attempt']:
            entry.update(ultrapassou_ms=row['t'],ultrapassou_id=row['pictureBeyond'])
        if line.startswith('picture=') and incident:
            windows.append({**prefix,**incident,**row})
        if line.startswith('task=segment'):faults.append(row)
        if line.startswith('loss=') and 'first404' in row:lost.append({**prefix,**row,'tarefas':len(faults)})
        if line.startswith('sportCase='):
            incident=row;faults=[];current=None;lastID=None
        if lab.startswith(('swap-','local-','sport-','joint-','display-')) and incident:
            if line.startswith('sportAttempt='):
                current={**prefix,**incident,**row,'capturas':0,'primeira':'ausente'}
                sportAttempts.append(current)
            if current and row.get('id')==current['id']:
                if line.startswith(('sportVideo=','sportAudio=','sportBoth=')):current.update(row)
                if line.startswith('visual='):
                    if current['capturas']==0:
                        current.update(primeira=row['visual'],primeira_ms=row['t'])
                        if lastID:
                            current.update(anterior=lastID['visual'],intervalo_ms=int(row['t'])-int(lastID['t']),
                                delta_id_ms=round((int(row['visual'])-int(lastID['visual']))*1001/24,2))
                    lastID=row
                    current.update(capturas=current['capturas']+1,ultima=row['visual'],ultima_ms=row['t'])
            if line.startswith('sport404='):faults.append(row)
            if line.startswith('sportSwitch='):seeks.append({**prefix,**incident,**row})
            if line.startswith(('sportManual=','sportTask=','sportFatal=','sportSwitch=','sport404=','sportArm=','sportSeek=','sportRetry=','sportAttempt=','sportBoth=','sportCommand=','sportPost=','sportVideo=','sportAudio=')):
                signals.append({**prefix,**incident,**row})
            if line.startswith('sportResult='):
                sports.append({**prefix,**incident,**row,'http404':len(faults),'reservas':'/'.join(x['reserve'] for x in faults),
                    'delta404':int(faults[1]['sport404'])-int(faults[0]['sport404']) if len(faults)>=2 else ''})
for file,rows in [('janela',borders),('escolha',choices),('navegacao',nav),('superficie',bind),('comandos',cmds),('retornos',startFrames),('sport-retornos',sportAttempts),('incidentes',summary),('blocos',live),('hd-resumo',long),('intervalos',ranges),('imagem',windows),('sport-ensaios',sports),('sport-eventos',signals),('sport-trocas',seeks),('perdas-hls',lost)]:save(file+'.csv',rows)
save('metricas.csv',[dict(cenario=c,versao=v,metrica=m,**measurements(values)) for (c,v,m),values in sorted(metrics.items())])

# A origem dos dois relógios é a primeira solicitação ao gerador TestTimeline.
# Somente a primeira imagem de cada tentativa. IDs de quadros a 24000/1001.
comparisons=[]
for (lab,directory),log in groups.items():
    if not lab.startswith(('lag-','loss-')):continue
    scene=None
    for line,row in log:
        if line.startswith('case='):
            scene=row
            ticks=[];costs=[];first=None;after=None;last=None;fail=None;skip=None
        if scene is None or scene['fault'] not in ('single404','paced404','shifted404','late404'):continue
        if line.startswith('lagSample=') and not fail:costs.append(row)
        if line.startswith('task=segment status=404'):fail=row
        if line.startswith('t=') and 'point' in row:
            if not fail and int(row['point'])>=0:ticks.append(row)
            if after is None and fail:after=row
        if line.startswith('beyondMs=') and skip is None:skip=row
        if line.startswith('generation=') and fail and not first:first=row
        if line.startswith('picture=') and first and last is None and row['attempt']==first['attempt']:last=row
        if not line.startswith('loss='):continue
        r=dict(lab=lab,diretorio=directory,falha=scene['fault'],status=row['terminal'],reaberturas=row['reopens'],
            rejeicoes=row['rejected'],clip=fail['clip'] if fail else '',erro_ms=row['first404'])
        if ticks:
            t=ticks[-1]
            r.update(amostra_ms=t['t'],ponto_ms=t['point'],frente_ms=t['buffer'],descartes=t['dropped'],
                distancia_borda_ms=(int(t['applied'])+20)*3003-int(t['point']),
                atraso_relogio_ms=int(t['t'])+51051-int(t['point']),
                principal_ms_mediana=median(int(x['main']) for x in ticks),principal_ms_max=max(int(x['main']) for x in ticks))
        if len(costs)>1:
            r.update(cpu_ms_s=round(1000*(int(costs[-1]['cpu'])-int(costs[0]['cpu']))/(int(costs[-1]['lagSample'])-int(costs[0]['lagSample'])),3),
                alturas=','.join(sorted(set(x['height'] for x in costs))), velocidades=','.join(sorted(set(x['speed'] for x in costs))))
        if after:r.update(apos_ms=after['t'],reserva_depois_ms=after['buffer'])
        if first:r.update(reativacao_ms=first['t'],erro_ate_tentativa=int(first['t'])-int(fail['t']),ponto_anterior=first['previous'])
        if skip:r.update(avanço_eixo_ms=skip['jump'])
        if last and int(last['last'])>=0:
            r.update(ultimo_id=last['last'],primeiro_id=last['picture'],tempo_entre_ms=int(last['t'])-int(last['lastAt']),
                delta_conteudo_ms=round((int(last['picture'])-int(last['last']))*1001/24,2),
                primeira_ms=last['t'],inicio_janela_teorico_ms=int(last['t'])//3003*3003)
        comparisons.append(r)
save('atraso.csv',comparisons)

# A amostra é o bloco, não cada consulta de CPU. Comparar uma edição com a
# outra na mesma bateria e no mesmo índice, sem misturar estados do medidor.
pairs=[]
indexed=defaultdict(dict)
for r in live:
    if r['lab'].startswith('block-'):
        ordinal=int(r['diretorio'].split('-')[-2])
        indexed[(r['lab'],r['mode'],1 if ordinal<=4 else 2)][r['versao']]=r
for (lab,mode,index),versions in indexed.items():
    for l,r in [('A','C'),('B','D'),('B','A'),('D','C')]:
        if l not in versions or r not in versions:continue
        obj=dict(lab=lab,bloco=index,modo=mode,controle=l,comparado=r)
        for k in ('cpuPerS','pssMedian','pssDelta','interruptedMs','dropsPerMin','minAhead'):
            obj[k]=round(float(versions[r][k])-float(versions[l][k]),3)
        pairs.append(obj)
save('pares.csv',pairs)

# Reunir o instante do 404, o fatal e a saída da próxima tentativa.
# Associar um fatal somente à última tarefa 404 anterior na mesma tentativa.
def bycase(entries):
    return (entries['lab'],entries['diretorio'],entries['sportCase'],entries['policy'])
trials=defaultdict(list)
for entry in sportAttempts:trials[bycase(entry)].append(entry)
series=defaultdict(list)
for r in signals:series[bycase(r)].append(r)
details=[]; cancellations=[]; turns=[]
for key,log in groups.items():
    if not key[0].startswith(('local-','swap-','sport-','joint-','display-')):continue
    obs=None; fault=None; active=None; change=None; cmd=None; latest=None
    for line,row in log:
        if line.startswith('sportCase='):
            obs=dict(lab=key[0],diretorio=key[1],sportCase=row['sportCase'],policy=row['policy'])
            fault=None;active=None;change=None;cmd=None;latest=None
        if not obs:continue
        if line.startswith('sportAttempt='):
            active=row['id']
            if fault and fault.get('fatal'):
                fault.update(tentativa_nova=active,ate_tentativa=int(row['sportAttempt'])-int(fault['fatal']))
                for other in trials[bycase(obs)]:
                    if other['id']==active:
                        for field in ('primeira_ms','sportVideo','sportAudio','sportBoth'):
                            if field in other:fault['fatal_ate_'+field]=int(other[field])-int(fault['fatal'])
                        for field in ('capturas','anterior','primeira','delta_id_ms','intervalo_ms','ultima_ms'):
                            if field in other:fault[field]=other[field]
            fault=None
        if line.startswith('sport404='):
            latest=row
            fault={**obs,'tentativa':active,**row}
            details.append(fault)
        if line.startswith('sportTask=') and fault and row.get('status')=='404':
            fault.update(tarefa=row['id'],duracao_tarefa=row['duration'],reserva_tarefa=row['reserve'],ms_tarefa=row['sportTask'])
        if line.startswith('sportFatal=') and fault:
            fault.update(fatal=row['sportFatal'],codigo=row['code'],reserva_fatal=row['reserve'],
                         ate_fatal=int(row['sportFatal'])-int(fault['sport404']))
        if line.startswith('sportCommand='):
            cmd={**obs,**row,'novos_get_mesmo':0,'get_apos_saida':0,'clip':(latest or {}).get('clip','')}
            cancellations.append(cmd)
        if line.startswith('sportGet=') and cmd and int(row['sportGet'])>int(cmd['sportCommand']):
            if row['step']=='5' and row['clip']==cmd['clip']:cmd['novos_get_mesmo']+=1
            if cmd['action']=='exit':cmd['get_apos_saida']+=1
        if line.startswith('sportSwitch='):
            change={**obs,**row,'distancia_ms':int(row['proposed'])-int(row['target']) if row['proposed']!='null' else ''}
            turns.append(change)
        if change and line.startswith('sportSeek=') and row['reason']=='1' and 'destino' not in change and 0<=int(row['sportSeek'])-int(change['sportSwitch'])<5000:
            change.update(de=row['from'],destino=row['to'],tempo_ms=int(row['sportSeek'])-int(change['sportSwitch']))
        if change and line.startswith('sportTick=') and row['playing']=='true' and 'tocando' not in change:
            change.update(tocando=row['sportTick'],seq=row['seq'],posicao=row['pos'],quadros=row['frames'],
                          audio=row['audio'],resolucao=row['resolution'])
        if change and line.startswith('sportBinding=') and row['current']=='true' and int(row['frames'])>0 and 'vinculo' not in change:
            change.update(vinculo=row['sportBinding'])
save('sport-falhas.csv',details)
save('sport-comandos.csv',cancellations)
save('sport-destinos.csv',turns)
bound=defaultdict(list)
for r in bind:
    if r.get('binding'):bound[(r['lab'],r['index'],r['binding'],r['players'])].append(r)
save('vinculo.csv',[dict(lab=k[0],versao=k[0][-1],ordem=k[1],caso=k[2],instancia=k[3],n=len(rows),
    ligado=sum(r['current']=='true' for r in rows),visivel=sum(r['shown']=='true' for r in rows),
    valido=sum(r['valid']=='true' for r in rows),video=max([int(r['frames']) for r in rows if r['frames'].isdigit()]or [-1]),
    audio=max([int(r['audio']) for r in rows if r['audio'].isdigit()]or [-1]),ultima_altura=rows[-1]['height'])
    for k,rows in bound.items()])

# Comparar 1002 e comandos do usuário no mesmo relógio do ensaio.
clockEvents=[]
for (lab,directory),log in groups.items():
    if not lab.startswith(('clock-','vodclock-')):continue
    for line,row in log:
        if line.startswith(('clockError=','clockState=','clockJump=','clockTick=','command=')):
            clockEvents.append({'lab':lab,'diretorio':directory,**row})
save('relogio.csv',clockEvents)

interruptions=[]
for (lab,directory),log in groups.items():
    if not lab.startswith(('clock-','vodclock-')):continue
    samples=[];elapsed=None;manual=None;events=[];commands=[];errors=[];speeds=set()
    for line,r in log:
        if 'clockError' in r:errors.append(r['code'])
        if 'clockTick' in r:speeds.add(r['speed'])
        if 'clockState' in r:
            now=int(r['clockState'])
            if r['playing']=='false':elapsed=now;manual=r['ready']=='false'
            elif elapsed is not None:
                if manual:commands.append(now-elapsed)
                else:events.append(now-elapsed)
                elapsed=None
        if 'pssKiB' in r and 'mainMs' in r:samples.append(r)
    if not samples:continue
    end=int(samples[-1]['t'])
    interruptions.append(dict(lab=lab,diretorio=directory,duracao_ms=end,paradas=len(events),paradas_h=round(len(events)*3600000/end,3),
        parado_ms=sum(events),paradas_ms='|'.join(map(str,events)),pausas_do_usuario_ms='|'.join(map(str,commands)),
        erros='|'.join(errors),velocidades='|'.join(sorted(speeds)),aberta=elapsed is not None))
save('interrupcoes.csv',interruptions)

# Identificar observações descritivas separadamente dos testes com asserção.
sessions=[]
for (lab,directory),log in groups.items():
    if lab not in ['vod','vod2','vod3']:continue
    for line,obj in log:
        if ' PASS ' not in line: continue
        kind,stimulus=line.split()[:2]
        sessions.append(dict(lab=lab,diretorio=directory,tipo=kind,estimulo=stimulus,**obj))
save('vod.csv',sessions)

# Contraprova de destino com origem de programa conhecida e sem seek real.
# No programa de 20 clipes, a posição inicial observada é o começo do 18º.
anchors=[]
for r in comparisons:
    if not r.get('primeira_ms'):continue
    observed=int(r['primeira_ms'])
    target=int(r['reativacao_ms'])
    log=groups[(r['lab'],r['diretorio'])]
    replies=[o for line,o in log if 'requested' in o and o.get('fault')==r['falha'] and
        int(r['erro_ms'])<int(o['requested'])<=observed]
    if not replies:continue
    selected=min(replies,key=lambda x:abs(int(x['requested'])-target))
    old=int(r['ultimo_id'])
    new=int(r['primeiro_id'])
    first=int(selected['sent'])*72
    expected=first+17*72
    within=max(first,old+1)
    anchors.append(dict(lab=r['lab'],diretorio=r['diretorio'],falha=r['falha'],instante_lista_ms=selected['requested'],
        sequencia=selected['sent'],primeiro_na_janela=first,anterior=old,proximo_candidato=within,padrao_previsto=expected,
        primeira_imagem=new,desvio_padrao_quadros=new-expected,
        expirado_estimado_ms=round(max(0,first-old-1)*1001/24,2),adicional_estimado_ms=round(max(0,new-within)*1001/24,2)))
save('ancoras.csv',anchors)

# Não confundir o primeiro frame da preparação padrão com a posição após o seek.
snapshots=[]
for (lab,directory),log in groups.items():
    if not lab.startswith('display-') or not directory.endswith('full'):continue
    before=None; change=None; candidate=None; checked=set()
    for line,r in log:
        if line.startswith('sportCase='):
            case=r['sportCase'];before=None;change=None;candidate=None;checked=set()
        if line.startswith('sportSwitch='):
            change=r
            if before:candidate=before
        if line.startswith('visual='):
            if candidate and change and r['id']!=candidate['id']:
                ms=int(r['t'])-int(change['sportSwitch'])
                for mark in (0,3000,5000,10000):
                    if ms>=mark and mark not in checked:
                        checked.add(mark)
                        last=int(candidate['visual']); current=int(r['visual'])
                        snapshots.append(dict(lab=lab,caso=case,limiar_ms=mark,decorrido_ms=ms,anterior=last,imagem=current,
                            delta_conteudo_ms=round((current-last)*1001/24,2),id=r['id']))
            before=r
save('sport-cenas.csv',snapshots)
