"""Check the archived experiment. These are observations, not acceptance thresholds for a new app."""
from pathlib import Path
from collections import Counter
import csv, sys, tempfile, shutil, subprocess

root=Path(sys.argv[1]).resolve()
lab=Path(__file__).resolve().parent
def rows(name):
    with (root/(name+'.csv')).open() as f:
        return list(csv.DictReader(f))
def key(r):return tuple(r[c] for c in ('ensaio','caso','rodada'))
with tempfile.TemporaryDirectory() as tmp:
    d=Path(tmp)
    shutil.copy(root/'eventos.csv',d)
    subprocess.run([sys.executable,lab/'medir.py',d],check=True)
    for name in ('execucoes','trocas','segmentos','tela','reaberturas'):
        f=name+'.csv'
        assert (root/f).read_bytes()==(d/f).read_bytes(),f
for folder in (root, root/'repeticao'):
    subprocess.run([sys.executable,lab/'validar.py',folder],check=True)
assert len(rows('regressao'))==108
assert len(rows('preliminar'))==18
assert sum(x['terminal']=='true' for x in rows('preliminar'))==12
assert len(rows('delegacao'))==10
assert all((r['efeito']=='ok')==(r['versao']=='3ab9ca9c5') for r in rows('delegacao'))
assert len(rows('trecho'))==8
assert sum(int(x['quadros']) for x in rows('midia'))==4320
assert sum(len(x['tons'].split()) for x in rows('midia'))==60
assert len(rows('android'))==11
assert len({r['hash_lista'] for r in rows('android')})==1
assert len({r['artefato'] for r in rows('android')})==11
e={key(x):x for x in rows('execucoes') if x['ensaio'].startswith('c27')}
assert Counter(k[0] for k in e)==dict(zip(
    ['c27study-G','c27study-P','c27study-V','c27cover-V','c27cover-W','c27start-U','c27start-R','c27start-T'],
    [5,7,6,6,6,6,6,6]))
print('Resolução e velocidade',Counter((r['resolucao'],r['velocidade']) for r in e.values()))
print('Quadros descartados, variação',min(int(r['descartes_delta']) for r in e.values()),max(int(r['descartes_delta']) for r in e.values()))
assert all(int(r['audio_delta'])>0 and int(r['video_delta'])>0 for r in e.values())
holes=[r for r in rows('segmentos') if r['ensaio']=='c27study-G']
assert len(holes)==5
for r in holes:
    assert r['clip']=='75' and r['ultrapassou']=='True'
    assert int(r['fatais'])==int(e[key(r)]['fatals'])
    assert (int(r['amostras_no_trecho'])>0)==(r['caso'] in ('hole-third','hole-fourth'))
    assert (int(r['avisos_gap'])>0)==(r['caso'] in ('hole-gap','hole-falsegap'))
assert sum(int(r['fatais']) for r in holes)==6
p=[r for r in rows('trocas') if r['ensaio']=='c27study-P']
assert len(p)==7 and all(e[key(r)]['fatals']=='0' for r in p)
assert sum(int(r['buffering_apos_ativar']) for r in p)==2
assert len(rows('tela'))==36
for r in rows('tela'):
    assert key(r) in e
    assert 0<=int(r['antigas_em_reproducao'])<=int(r['tela_antiga'])<=int(r['legiveis'])<=int(r['capturas_apos'])
    if r['ensaio'].endswith(('-V','-W')) and r['caso']=='ab-delayed-trim-paced':
        assert r['destino_observado']=='preserva_atraso'
        assert int(r['erro_ativo_ms'])<=-5000 and int(r['antigas_em_reproducao'])>0
print('Registros e tabelas conferidos em',len(e),'execuções novas.')
