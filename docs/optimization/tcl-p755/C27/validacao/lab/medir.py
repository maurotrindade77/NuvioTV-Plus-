"""Rebuild measurements from sanitized synthetic test events. No Android device required."""
import csv
from pathlib import Path
import re
import sys
from collections import defaultdict

root=Path(sys.argv[1])
def save(file,items):
    if not items:return
    columns=list(dict.fromkeys(col for row in items for col in row))
    with (root/(file+'.csv')).open('w') as f:
        out=csv.DictWriter(f,columns,lineterminator='\n')
        out.writeheader()
        out.writerows(items)
def stamp(frame):return round(int(frame)*1001/24)
def field(item,k):
    return int(item[k]) if item is not None else None

events=defaultdict(list)
for row in csv.DictReader((root/'eventos.csv').open()):
    key=(row['ensaio'],row['caso'],row['rodada'])
    events[key].append(dict(re.findall(r'(\w+)=([^ ]+)',row['dado'])))
scenes=[]
coverage=[]
fails=[]
runs=[]
bursts=[]
for (trial,case,repeat),stream in events.items():
    h=dict(ensaio=trial,caso=case,rodada=repeat)
    def get(k):return [r for r in stream if k in r]
    result,=get('sportResult')
    assert result['sportResult']==case
    end=int(result['t'])
    ticks=get('sportTick')
    playing=[r for r in ticks if r['playing']=='true']
    pics=[r for r in get('visual') if int(r['t'])<=end]
    fatals=get('sportFatal')
    assert int(result['fatals'])==len(fatals)
    assert playing and pics, h
    pairs=get('sportBoth')
    requests=[r for r in get('sportGet') if int(r['sportGet'])<=end]
    misses=[r for r in get('sport404') if int(r['sport404'])<=end]
    quality=' '.join(sorted({x['resolution'] for x in playing}))
    speed=' '.join(sorted({x['speed'] for x in playing}))
    counters=defaultdict(list)
    for x in playing:counters[x['id']].append(x)
    def delta(k):
        return sum(int(a[-1][k])-int(a[0][k]) for a in counters.values()
                   if a[0][k].isdigit() and a[-1][k].isdigit())
    runs.append(dict(**h,**{k:result[k] for k in ['elapsed','errors','fatals','worstGap','bothMs','attemptsChanged','pictures','faults','terminal']},
        respostas404=len(misses),gets=len(requests),resolucao=quality,velocidade=speed,
        video_delta=delta('frames'),audio_delta=delta('audio'),descartes_delta=delta('drop')))
    if any(x['fail']=='true' for x in requests):
        for clip in sorted({int(r['clip']) for r in requests if r['fail']=='true'}):
            start=clip*72
            missing=[r for r in misses if int(r['clip'])==clip]
            this=[r for r in requests if int(r['clip'])==clip]
            terminal=[r for r in get('sportTask') if r.get('status')=='404' and
                int(this[0]['sportGet'])<=int(r['sportTask'])<=end and
                next((int(m['clip']) for m in reversed(misses) if int(m['sport404'])<=int(r['sportTask'])),None)==clip]
            # Chronology, not proof of a terminal event's cause. A second injected
            # incident may not have finished before observation ended.
            errors=[r for r in fatals if next((int(m['clip']) for m in reversed(misses) if int(m['sport404'])<=int(r['sportFatal'])),None)==clip]
            target=[r for r in pics if start<=int(r['visual'])<start+360]
            pre=next((r for r in reversed(pics) if int(r['visual'])<start),None)
            post=next((r for r in pics if int(r['visual'])>=start+360),None)
            recovered=next((r for r in this if r['fail']=='false'),None)
            previous=None
            for i,r in enumerate(errors):
                time=int(r['sportFatal'])
                nxt=next((q for q in requests if int(q['sportGet'])>=time),None)
                gap=next((a for a in get('gapAt') if int(a['gapAt'])>=time),None)
                bursts.append(dict(**h,clip=clip,ordem=i+1,fatal_ms=time,code=r['code'],
                    reserva_ms=r['reserve'],proximo_get_ms=field(nxt,'sportGet'),clip_seguinte=field(nxt,'clip'),
                    repetiu=(int(nxt['clip'])==clip if nxt else None),falhou=(nxt['fail'] if nxt else None),
                    atraso_get_ms=field(nxt,'sportGet')-time if nxt else None,
                    gap_declarado_ms=field(gap,'gapAt')))
            t=field(terminal[0],'sportTask') if terminal else None
            f=field(errors[0],'sportFatal') if errors else None
            nextboth=next((int(r['sportBoth']) for r in pairs if f and int(r['sportBoth'])>f),None)
            fails.append(dict(**h,clip=clip,gets=len(this),respostas404=len(missing),fatais=len(errors),
                quarta_reserva_ms=field(this[3],"reserve") if len(this)>3 else None,
                primeiro_ok_ms=field(recovered,'sportGet'),fim_carga_404_ms=t,
                reserva_no_fim_ms=field(terminal[0],'reserve') if t else None,fatal_ms=f,
                ate_fatal_ms=f-t if f and t else None,proximo_avanco_ms=nextboth,
                intervalo_ms=nextboth-f if nextboth else None,
                avisos_gap=sum(int(m['clip'])==clip for m in get('gapAt')),
                quadro_inicial=start,ultimo_quadro=start+359,amostras_no_trecho=len(target),
                quadro_pre=field(pre,'visual'),quadro_pos=field(post,'visual'),
                primeiro_quadro_no_trecho=field(target[0],'visual') if target else None,
                ultrapassou=post is not None))
    if not get('sportSwitch'): continue
    sw,=get('sportSwitch')
    t=int(sw['sportSwitch'])
    aim=int(sw['absolute'])
    old=[x for x in pics if int(x['t'])<t]
    assert old, h
    aid=old[-1]['id']
    after=[x for x in pics if int(x['t'])>t and x['id']!=aid]
    newer=[x for x in ticks if int(x['sportTick'])>t and x['id']!=aid and int(x['seq'])>=0]
    active=next((x for x in newer if x['playing']=='true'),None)
    assert newer, h
    initial=newer[0]
    pos=int(initial['seq'])*int(initial['step'])*3003
    extent=90090 if case=='ab-shared' else 150150
    first=after[0] if after else None
    since=field(active,'sportTick')
    first_active=next((x for x in after if since and int(x['t'])>=since),None)
    def error(pic):return stamp(pic['visual'])-aim if pic else None
    marked=next((x for x in after if int(x['t'])>=t+5000),None)
    hints=get('hintAt')
    scenes.append(dict(**h,troca=t,instante=aim,inicio_B=pos,alvo_B=aim-pos,
        fim_apos_alvo_ms=pos+extent-aim,dentro=0<=aim-pos<extent,orientacao_ms=field(hints[0],'suggested') if hints else None,
        padrao_ms=initial['default'],erro_padrao_ms=pos+int(initial['default'])-aim,
        verificado=any(x.get('event')=='verified' for x in get('sportAction')),
        anterior=old[-1]['visual'],primeiro=field(first,'visual'),erro_inicial_ms=error(first),
        ativo_apos_ms=since-t if since else None,quadro_ativo=field(first_active,'visual'),erro_ativo_ms=error(first_active),
        avancou_aos_5s_ms=error(marked),
        menor_reserva_ativa=min((int(x['total']) for x in newer if x['playing']=='true' and int(x['sportTick'])-t<=15000),default=None),
        buffering_apos_ativar=sum(since is not None and x['state']=='2' and int(x['sportTick'])>since for x in newer)))
    screen=get('screenAt')
    if not screen:continue
    pre=[x for x in screen if int(x['end'])<t and int(x['frame'])>=0]
    layer=[x for x in get('layers') if int(x['layers'])>t and x['id']!=aid]
    start_display=int(layer[0]['layers']) if layer else t
    fresh=[x for x in screen if int(x['screenAt'])>=start_display]
    ok=[x for x in fresh if int(x['frame'])>=0]
    stale=[x for x in ok if stamp(x['frame'])<aim-1000]
    surface=[x for x in after if error(x)<-1000]
    correct=next((x for x in ok if stamp(x['frame'])>=aim-1000),None)
    firstOff=next((int(x['layers']) for x in layer if x['overlay']=='false'),None)
    firstpart=next(iter(get('partitionAt')),None)
    firstproof=next(iter(get('confirmedAt')),None)
    allowed=next((x for x in get('gateAt') if x['waiting']=='false'),None)
    wait=field(allowed,'elapsed')
    requested=int(sw['applied']) if sw['applied'].isdigit() else None
    fallback=150150-60060+requested if requested is not None and 0<=requested<=60060-15015 else None
    expected=aim-pos+requested-int(sw['old']) if requested is not None else None
    seeks=[x for x in get('sportSeek') if t<int(x['sportSeek'])<=end and x['reason']=='1']
    seek=seeks[0] if seeks else None
    path='sem_evento'
    if seek:
        path='preserva_atraso' if field(seek,'to')==fallback else 'coincide_com_cena' if field(seek,'to')==expected else 'outro'
    coverage.append(dict(**h,ativada=layer[0]['enabled'] if layer else None,
        player_novo_ms=start_display-t,
        pedido_A_ms=requested,alvo_equivalente_ms=expected,mesmo_atraso_ms=fallback,
        buscas_observadas=len(seeks),primeira_busca_ms=field(seek,'to'),destino_observado=path,
        erro_ativo_ms=error(first_active),
        verificado=scenes[-1]['verificado'],
        espera_ms=wait,limite_ms=1200 if trial.endswith(('-T','-R')) else None,
        callback_ativo=firstproof['callback'] if firstproof else None,
        comprovacao_ms=field(firstproof,'confirmedAt')-field(firstpart,'partitionAt') if firstpart and firstproof else None,
        liberacao_menos_prova_ms=field(allowed,'gateAt')-field(firstproof,'confirmedAt') if allowed and firstproof else None,
        removeu_apos_ms=firstOff-t if firstOff else None,
        retida=len([x for x in get('cover') if x['cover']=='held']),
        liberada=len([x for x in get('cover') if x['cover']=='released']),
        capturas_antes=len(pre),capturas_apos=len(fresh),legiveis=len(ok),
        superficie_antiga=len(surface),tela_antiga=len(stale),
        antigas_em_reproducao=sum(since is not None and int(x['screenAt'])>=since for x in stale),
        imagem_antiga=' '.join(str(x['frame']) for x in stale),
        primeiro_erro_tela_ms=stamp(ok[0]['frame'])-aim if ok else None,
        primeira_util_apos_ms=int(correct['end'])-t if correct else None,
        erro_primeira_util_ms=stamp(correct['frame'])-aim if correct else None,
        ativa_apos_ms=since-t if since else None,
        tela_util_menos_ativa_ms=int(correct['end'])-since if correct and since else None,
        maior_intervalo_ms=max([int(b['end'])-int(a['end']) for a,b in zip(fresh,fresh[1:])],default=None)))
for name,table in [('execucoes',runs),('segmentos',fails),('reaberturas',bursts),('trocas',scenes),('tela',coverage)]:
    save(name,table)
    print(name,len(table))
