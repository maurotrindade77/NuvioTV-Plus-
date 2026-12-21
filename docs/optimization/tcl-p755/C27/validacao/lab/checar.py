"""Rebuild playback tables from the archived, synthetic Android observations."""
import csv,sys,tempfile,shutil,subprocess
from pathlib import Path
from collections import Counter
d=Path(sys.argv[1]).resolve()
def rows(name):
    return list(csv.DictReader((d/(name+'.csv')).open()))
assert len(rows('android'))==6
assert len({r['midia'] for r in rows('android')})==1
assert len(rows('local'))==121
assert len(rows('comparacao-http'))==10
assert sum(r['c26_s']!=r['c27_s'] for r in rows('comparacao-http'))==5
assert all(r['prazo_servidor_s']==r['c27_s'] for r in rows('comparacao-http'))
assert len(rows('atualizacao'))==24
for r in rows('atualizacao'):
    assert int(r['code'])==(1111 if r['etapa']=='seed' else 1112)
assert len(rows('testes-c27'))==26
assert not any(int(r['errors'])+int(r['failures']) for r in rows('jvm'))
assert Counter(r['ensaio'] for r in rows('execucoes'))=={'C26-H':12,'C27-K':12,'C26-J':6,'C27-L':6,'C26-A':14,'C27-C':14}
with tempfile.TemporaryDirectory() as tmp:
    folder=Path(tmp)
    shutil.copy(d/'eventos.csv',folder)
    subprocess.run([sys.executable,Path(__file__).with_name('medir.py'),folder],check=True)
    for name in ['execucoes','segmentos','trocas','tela','reaberturas']:
        table=name+'.csv'
        assert (folder/table).read_bytes()==(d/table).read_bytes(),name
print('Tabelas e contagens verificadas.')

# Cross-check the published comparisons, including the negative controls.
assert len(rows('eventos'))==32490
assert all(r['code']=='2004' for r in rows('reaberturas'))
for group,expected in [('testFullDebugUnitTest',(4100,1)),('testFullReleaseUnitTest',(573,0))]:
    cases=[r for r in rows('jvm') if r['tipo']==group]
    assert tuple(sum(int(r[k]) for r in cases) for k in ('tests','skipped'))==expected
    assert len({r['teste'] for r in rows('testes-c27') if r['tipo']==group})==13
for a,b in [('C26-H','C27-K'),('C26-J','C27-L'),('C26-A','C27-C')]:
    def cases_for(group):
        return Counter((r['caso'],r['rodada']) for r in rows('execucoes') if r['ensaio']==group)
    assert cases_for(a)==cases_for(b)
for v,fatal,missing in [('C26',10,38),('C27',7,42)]:
    batch=[r for r in rows('execucoes') if r['ensaio'].startswith(v)]
    assert sum(int(r['fatals']) for r in batch)==fatal
    assert sum(int(r['respostas404']) for r in batch)==missing
    assert all(r['terminal']=='false' and r['resolucao']=='1920x1080' and r['velocidade']=='1.0' for r in batch)
for group in ('C26-J','C27-L'):
    s={r['caso']:r for r in rows('segmentos') if r['ensaio']==group}
    assert s['hole-exhausted']['fatais']=='3' and s['hole-fourth']['fatais']=='1'
    assert s['hole-third']['fatais']=='0'
    for case,reserve in [('hole-return',19046),('movie',46496),('series',46355)]:
        assert int(s[case]['quarta_reserva_ms'])==(reserve if group=='C27-L' else 0)
        assert s[case]['fatais']==('0' if group=='C27-L' else '1')
        assert int(s[case]['amostras_no_trecho'])>0
def paced(group):
    return [r for r in rows('tela') if r['ensaio']==group and r['caso'] in
            ('ab-delayed-trim-paced','ab-delayed-trim-paced-timeout')]
old,new=paced('C26-H'),paced('C27-K')
assert len(old)==len(new)==5
assert all(int(r['erro_ativo_ms'])<-5000 for r in old)
assert all(0<int(r['erro_ativo_ms'])<500 and r['destino_observado']=='coincide_com_cena' for r in new)
assert sum(int(r['legiveis']) for r in new)==19 and all(r['tela_antiga']=='0' for r in new)
print('32 pares de reprodução, contraprovas, reservas e contagens de testes conferidos.')
