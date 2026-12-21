"""Separate failed attempts, ExoPlayer replacements and actual resumption.
The last columns are a replay of observed requests, NOT player test results.
"""
import sys,csv,re
from pathlib import Path
from collections import defaultdict

def read(base,name):
    with (base/(name+'.csv')).open() as f:return list(csv.DictReader(f))

def save(d,name,rows):
    with (d/(name+'.csv')).open('w') as f:
        w=csv.DictWriter(f,list(rows[0]),lineterminator='\n')
        w.writeheader()
        w.writerows(rows)

def key(r):return r['ensaio'],r['caso'],r['rodada']

def group(base):
    events=defaultdict(list)
    for r in read(base,'eventos'):
        events[key(r)].append(dict(re.findall(r'(\w+)=([^ ]+)',r['dado'])))
    return events

def analyse(base,saved):
    events=group(base)
    results=[]
    sequence=[]
    policy=[]
    for r in read(base,'segmentos'):
        trial,case,rep=key(r)
        if saved and (not trial.startswith('C27') or case not in ('hole-exhausted','persistent','hole-fourth','hole-return')):continue
        if not r['respostas404'] or int(r['respostas404'])==0:continue
        h=dict(ensaio=trial,caso=case,rodada=rep,bloco=r['clip'])
        data=events[key(r)]
        clip=int(r['clip'])
        first=min(int(q['sport404']) for q in data if 'sport404' in q and int(q['clip'])==clip)
        fatals=[int(q['sportFatal']) for q in data if 'sportFatal' in q and int(q['sportFatal'])>=first]
        def after(event,t):
            return [q for q in data if event in q and int(q[event])>=t]
        joint=after('sportBoth',fatals[0]) if fatals else []
        got=int(joint[0]['sportBoth']) if joint else None
        elapsed=got-fatals[0] if got else None
        attempts=[q for q in after('sportAttempt',first) if not got or int(q['sportAttempt'])<=got]
        players=[q for q in after('sportPlayer',first) if not got or int(q['sportPlayer'])<=got]
        repeated=0
        recoverable=0
        replacements=0
        for j,t in enumerate(fatals):
            if got and t>=got: break
            loads=after('sportGet',t)
            if not loads: continue
            req=loads[0]
            target=int(req['clip'])
            first_in_b=int(req['first'])
            same=target==clip
            missing=req['fail']=='true'
            repeated+=int(same and missing)
            recoverable+=int(same and not missing)
            replacements+=int(not same)
            sequence.append(dict(**h,ordem=j+1,fatal_ms=t,proximo_get_ms=req['sportGet'],espera_ms=int(req['sportGet'])-t,
                primeiro_na_janela=first_in_b,alvo_padrao_teorico=first_in_b+35,
                destino=target,mesmo_bloco=same,recusado=missing))
        results.append(dict(**h,politica=next(q.get('policy','') for q in data if 'sportCase' in q),
            respostas_404=r['respostas404'],reserva_fim_da_carga_ms=r['reserva_no_fim_ms'],ate_fatal_ms=r['ate_fatal_ms'],
            fatais=r['fatais'],tentativas_novas=len(attempts),players_novos=len(players),
            mesmo_bloco_recusado=repeated,mesmo_bloco_servido=recoverable,bloco_diferente=replacements,
            retomada_apos_fatal_ms=elapsed,amostras_no_trecho=r['amostras_no_trecho'],
            amostra_pre=r['quadro_pre'],amostra_pos=r['quadro_pos']))
        if saved and fatals:
            # Upper bound only. Keep timestamps and outcomes fixed. Holding the
            # first GET instead of preparing first requires an unproven handoff.
            policy.append(dict(**h,preparacoes=len(attempts),aberturas_sem_midia=repeated,
                se_esperar_resposta=len(attempts)-repeated,
                sucesso_perdido_se_bloquear=recoverable,ganho_tempo_modelado_ms=0,
                bloco_original_irrecuperavel=r['amostras_no_trecho']=='0'))
    return results,sequence,policy

if __name__=='__main__':
    base,out=map(Path,sys.argv[1:3])
    ref,trace,replay=analyse(base,True)
    assert len(ref)==4 and sum(int(x['fatais']) for x in ref)==7
    assert sum(x['mesmo_bloco_recusado'] for x in ref)==4
    assert sum(x['mesmo_bloco_servido'] for x in ref)==1
    assert sum(x['players_novos'] for x in ref)==4
    assert all(x['destino']==x['alvo_padrao_teorico'] for x in trace)
    save(out,'projecao',replay)
    if (out/'eventos.csv').is_file():
        other,seq,_=analyse(out,False)
        ref+=other
        trace+=seq
    save(out,'incidentes',ref)
    save(out,'retomadas',trace)
    print(len(ref),'incidentes',len(trace),'retomadas observadas')
