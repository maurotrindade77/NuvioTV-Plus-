"""Distinguish actual media progress, player instances, attempted requests and buffer samples."""
from incidentes import group,read,key,save
import sys,re
from pathlib import Path
d=Path(sys.argv[1])
groups=group(d)
def number(rec,what):return int(rec[what]) if rec and what in rec else None
def values(events,field):return [x for x in events if field in x]
def head(a):return a[0] if a else None
rows=[]
for x in read(d,'trocas'):
    trial,case,rep=key(x)
    g=groups[key(x)]
    t=int(x['troca'])
    playing=int(x['ativo_apos_ms'])+t
    roll=head(values(g,'sportRoll'))
    before=[a for a in values(g,'sportTick') if int(a['sportTick'])<=t][-1]
    after=[a for a in values(g,'sportTick') if int(a['sportTick'])>=playing and a['id']!=before['id']]
    first=after[0]
    media=[a for a in values(g,'sportGet') if int(a['sportGet'])>t and a['step']=='5']
    stalls=[a for a in after if a['state']=='2']
    intervals=[(int(a['sportTick']),int(b['sportTick'])) for a,b in zip(after,after[1:]) if a['state']=='2']
    runs=sum(1 for a,b in zip(after,after[1:]) if a['state']!='2' and b['state']=='2')
    valid=next((a for a in values(g,'sportBoth') if int(a['sportBoth'])>=t and a['id']!=before['id']),None)
    advance=int(valid['sportBoth'])-t if valid else None
    rows.append(dict(ensaio=trial,caso=case,rodada=rep,rotas=' '.join(sorted({m['route'] for m in media})),
        espera_publicacao_ms=number(roll,'elapsed'),margem_publicada_ms=x['fim_apos_alvo_ms'],
        indicacao_ms=x['orientacao_ms'],desvio_ms=x['erro_ativo_ms'],ativacao_ms=x['ativo_apos_ms'],
        ate_avanco_conjunto_ms=advance,reserva_inicial_ms=first['total'],
        reserva_minima_ms=x['menor_reserva_ativa'],leituras_espera_apos_ativar=len(stalls),
        entradas_em_espera=runs,espera_amostrada_ms=sum(b-a for a,b in intervals),
        menor_reserva_em_espera_ms=min((int(q['total']) for q in stalls),default=None),
        observacao_apos_ativar_ms=int(after[-1]['sportTick'])-playing))
if rows:save(d,'borda-android',rows)
rows=[]
for x in (read(d,'segmentos') if (d/'segmentos.csv').exists() else []):
    trial,case,rep=key(x)
    g=groups[key(x)]
    loads=[a for a in values(g,'sportGet') if a['clip']==x['clip']]
    miss=[a for a in values(g,'sport404') if a['clip']==x['clip']]
    command=head(values(g,'sportCommand'))
    third=number(miss[2],'sport404') if len(miss)>2 else None
    fourth=number(loads[3],'sportGet') if len(loads)>3 else None
    refresh=next((int(a['sportList']) for a in values(g,'sportList') if third and int(a['sportList'])>=third),None)
    summary,=values(g,'sportResult')
    trace=' '.join(a['event'] for a in values(g,'sportAction') if a['phase']=='hls_segment_404')
    rows.append(dict(ensaio=trial,caso=case,rodada=rep,politica=summary['policy'],bloco=x['clip'],
        rota_e_resultado=' '.join(a['route']+('x' if a['fail']=='true' else '+') for a in loads),
        substituicao_ms=number(head(values(g,'sportReplace')),'sportReplace'),
        terceiro_404_ms=third,ate_lista_seguinte_ms=refresh-third if refresh else None,
        ate_pedido4_ms=fourth-third if third and fourth else None,
        reserva4_ms=x['quarta_reserva_ms'],fatais=summary['fatals'],trocas=summary['attemptsChanged'],
        maior_intervalo_ms=summary['worstGap'],amostras_no_trecho=x['amostras_no_trecho'],
        acao=command['action'] if command else None,
        pedidos_apos_comando=sum(int(a['sportGet'])>int(command['sportCommand']) for a in loads) if command else None,
        eventos=trace))
if rows:save(d,'segmentos-android',rows)
print(len(rows),'ocorrências emuladas')
