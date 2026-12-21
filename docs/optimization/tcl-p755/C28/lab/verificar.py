"""Verify derived observations and negative controls offline with Python 3.11+."""
from pathlib import Path
import subprocess,csv,sys,tempfile,shutil
from collections import Counter

lab=Path(__file__).resolve().parent
root=lab.parent
d=root/'data'
base=root.parent/'C27/validacao/data'
def rows(stem):
    with (d/(stem+'.csv')).open() as f:return list(csv.DictReader(f))
def column(stem):
    result={r['caso']:r for r in rows(stem)}
    assert len(result)==len(rows(stem))
    return result
def run(script,*args): subprocess.run([sys.executable,script,*args],check=True)
assert len(rows('local'))==121 and len({r['suite'] for r in rows('local')})==10
assert 'OK (121 tests)' in (d/'regressao-restrita.txt').read_text()
assert 'Tests run: 121,  Failures: 1' in (d/'regressao-ampla.txt').read_text()
assert 'TimeoutException' in (d/'regressao-ampla.txt').read_text()
control,exp,narrow=[column('http-'+name) for name in ('c27','espera','restrita')]
for name,current in [('c27',control),('espera',exp),('restrita',narrow)]:
    pilot=column('piloto-'+name)
    assert len(pilot)==21
    for case,item in pilot.items():
        assert all(item[k]==current[case][k] for k in ('pedidos','http','retry_after_s','bytes','integro'))
assert len(control)==25 and control.keys()==exp.keys()==narrow.keys()
for case,c in control.items():
    a,b=exp[case],narrow[case]
    if case=='natural_depois':
        assert a['integro']=='true' and b['http']==c['http']=='404'
        continue
    assert all(a[k]==b[k] for k in ('pedidos','http','retry_after_s','bytes','integro'))
    for row in (a,b,c):
        assert 3<=int(row['pedidos'])<=4 and int(row['reserva_final_ms'])>0
    if case in ('posterior','posterior_lento'):
        assert c['http']=='404' and b['integro']=='true' and int(b['bytes'])==1253020
    elif case=='indisponivel':
        assert a['http']==c['http']=='404' and c['pedidos']=='3' and b['pedidos']=='4'
    elif case=='limite':
        assert b['http']=='429' and b['retry_after_s']=='30'
    elif case=='midia_incorreta':
        assert b['http']=='200' and b['integro']=='false'
    else:assert all(c[k]==b[k] for k in ('pedidos','http','retry_after_s','bytes','integro'))
routes=column('rotas')
assert len(routes)==6 and [k for k,v in routes.items() if v['igual_referencia']=='true']==['copia']
assert routes['ausente']['acao_final']=='fatal_carga' and routes['unica']['acao_404']=='fatal_carga'
assert sum(int(x['quadros']) for x in rows('decodificacao'))==3600
assert len(rows('borda'))==12 and all(x['sufixo_ms']==x['referencia_ms'] for x in rows('borda'))
assert all((r['margem_c27']=='true')==(int(r['parte_inicial'])>=30) for r in rows('borda'))
assert Counter(x['decisao'] for x in rows('contraprovas'))=={'coincide':4,'rejeitar':11}
assert all(r['calculado_ms'] in ('',r['referencia_ms']) for r in rows('identidade'))
assert len(rows('identidade'))==7 and sum(bool(r['calculado_ms']) for r in rows('identidade'))==5
selection=rows('selecao')
assert len(selection)==24 and sum(r['manter_atual']=='true' for r in selection)==4
for r in selection:
    previous=r['anterior']=='true' and r['independentes']=='false'
    assert int(r['bloco_proposto'])==(65 if previous else 70)
    assert (r['manter_atual']=='true')==(previous and int(r['maior_leitura_relativa_us'])>0)
assert len(rows('relogios'))==30
for r in rows('relogios'):
    shift={'primeira':(25-int(r['primeiro_bloco_alternativo']))//5,
        'pdt_atrasado':-1,'pdt_adiantado':1,'pdt':0,'anterior':0}[r['origem']]
    assert int(r['deslocamento_ms'])==15015*shift
    assert (r['reter']=='false')==(r['independentes']=='true')
    assert int(r['bloco_proposto'])==(70 if r['independentes']=='true' else 65)-5*shift
partial=(d/'incompleto-I.txt').read_text()
assert 'Timed out at initial fixture playback' in partial
cross=partial.split('sportCase=hole-flag ')[1].split('sportCase=hole-early ')[0]
assert 'visual=5038' in cross and 'visual=5403' in cross and 'fatals=0' in cross
assert 'clip=75 step=5 route=2' in cross and 'clip=70 step=5 route=2' not in cross
assert 'sport404' not in partial.split('sportCase=hole-early ')[1]
counts={'C27-D':8,'C27-E':8,'C27-F':4,'C27-N':4,'C27-Q':4,'OBS-S':4,'C27-I':5,'C27-O':5,'RESTR-Y':4}
assert Counter(r['ensaio'] for r in rows('execucoes'))==counts
assert Counter(r['grupo'] for r in rows('actions'))=={'study':6,'late':4,'routes':5}
assert all(r['result']=='success' for r in rows('actions'))
assert {r['ensaio'] for r in rows('android')}==set(counts) and len(rows('android'))==9
for r in rows('android'):
    row,=[i for i in rows('actions') if i['name']=='repair-'+r['ensaio'][-1]]
    assert row['sha']==r['revisao'] and row['execucao']==r['execucao']
    assert r['midia']=='39c10e4017b6fabc386febb703b0d7f0ed3840a628af8f271c66e9db8b0765b1'
assert all(r['terminal']=='false' and r['resolucao']=='1920x1080' and r['velocidade']=='1.0' for r in rows('execucoes'))
assert len(rows('segmentos'))==30 and len(rows('trocas'))==16
assert len(rows('variantes'))==12
for r in rows('segmentos-android'):
    if r['acao']=='hold':assert r['pedidos_apos_comando']=='0'
    if r['caso']=='hole-next' and r['acao']!='hold':
        control_case=r['ensaio']=='C27-Q'
        assert int(r['fatais'])==int(r['trocas'])==int(control_case)
        assert (int(r['reserva4_ms'])==0)==control_case
        assert int(r['amostras_no_trecho'])>0
    if r['caso']=='hole-still':assert r['fatais']=='3' and r['amostras_no_trecho']=='0'
with tempfile.TemporaryDirectory() as temp:
    out=Path(temp)
    tables=['incidentes','retomadas','projecao']
    if (d/'eventos.csv').exists():
        shutil.copy(d/'eventos.csv',out)
        run(base.parent/'lab/medir.py',out)
        run(lab/'android.py',out)
        shutil.copy(d/'identidade.csv',out)
        run(lab/'margem.py',out)
        run(lab/'passagem.py',out)
        tables+=['margens','passagem','variantes','execucoes','segmentos','trocas','reaberturas','segmentos-android','borda-android']
    run(lab/'incidentes.py',base,out)
    for table in tables:
        name=table+'.csv'
        assert (out/name).read_bytes()==(d/name).read_bytes(),name
print('46 ensaios emulados, 24 seleções, 30 comparações de relógios, regressões, 75 cargas HTTP e repetição de 63 observações piloto, 6 rotas, 12 posições e 15 controles verificados.')
