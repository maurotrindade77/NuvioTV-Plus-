"""Auditoria C38. Python 3.11+, sem rede. Entrada: diretório com <artifact>.zip."""
import contextlib
import csv
import hashlib
import io
import json
import re
import runpy
import shutil
import sys
import tempfile
from pathlib import Path
from statistics import median
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
C38 = HERE.parents[1] / 'C38' / 'validacao'
STEP = 3003  # Apenas o gerador C24SportTest
BLOCK = 5 * STEP


def check(predicate, context):
    if not predicate:
        raise ValueError(context)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def restart(z, item):
    _, _, policy, dns = item['name'].split('-')
    path = f'upgrade/{dns}-restart/'
    data = json.loads(z.read(path+'restart.json'))
    log = data['events_ms_pid']
    begin, = [t for t, _, label in log if label == 'START']
    end, = [t for t, _, label in log if label == 'END']
    check(data['same_boot'] and begin < end, item)
    pid, = [p for t, p, event in log if begin < t < end and event == 'am_proc_start']
    marks = {}
    for t, p, label in log:
        if begin <= t <= end and p == pid:
            check(label not in marks, label)
            marks[label] = t - begin
    queue = {}
    if path+'broadcasts.json' in z.namelist():
        queue = json.loads(z.read(path+'broadcasts.json'))
        check(queue['idle'], item)
    check(bool(queue) == (item['run']=='52013814902'), item)
    check(data['passed'] == (data['exit_reason']=='NONE'), item)
    if not data['passed']:
        check('am_anr' in marks and 'APP' not in marks and 'TEST' not in marks, item)
        check(not z.read(path+'crash-frames.txt').strip(), item)
    return dict(artifact=item['artifact'], http=policy, dns=dns, queue_ms=queue.get('elapsed_ms'),
                prior_app=sum(t < begin and p != pid and label == 'APP' for t, p, label in log),
                pid=pid, bound_ms=marks['am_proc_bound'], attach_ms=marks['ATTACH'],
                bound_attach_ms=marks['ATTACH']-marks['am_proc_bound'],
                attach_listener_ms=marks['LISTENER']-marks['ATTACH'],
                listener_app_ms=marks['APP']-marks['LISTENER'] if 'APP' in marks else None,
                test_ms=marks.get('TEST'), anr_ms=marks.get('am_anr'),
                anr_death_ms=marks['am_proc_died']-marks['am_anr'] if 'am_anr' in marks else None,
                exit=data['exit_reason'], passed=data['passed'])


def audit(root, work):
    boots = []
    with (HERE/'artefatos.tsv').open() as f:
        for item in csv.DictReader(f, delimiter='\t'):
            path = root / (item['artifact']+'.zip')
            check(digest(path.read_bytes()) == item['sha256'], path)
            with ZipFile(path) as z:
                name = item['name']
                if name.startswith('tcl-upgrade-'):
                    boots.append(restart(z, item))
                elif name == 'timeline':
                    timeline = path
                else:
                    for member in z.namelist():
                        if re.fullmatch(r'repair-[A-Za-z0-9-]+/(revision.txt|timeline.sha256|full/(observations|instrument).txt)', member):
                            z.extract(member, work/name)
    check(len(boots) == 14 and sum(b['passed'] for b in boots) == 12, 'reinícios')
    with (HERE/'reinicios.csv').open('w') as out:
        writer = csv.DictWriter(out, fieldnames=boots[0], lineterminator='\n')
        writer.writeheader()
        writer.writerows(boots)
    # Reproduz o CSV original em outro diretório para não reescrever evidências.
    shutil.copy(C38/'cenas.py', work)
    with contextlib.redirect_stdout(io.StringIO()):
        args = sys.argv
        try:
            sys.argv = ['cenas.py', str(work)]
            collect = runpy.run_path(str(work/'cenas.py'))['collect']
        finally:
            sys.argv = args
    check((work/'cenas.csv').read_bytes() == (C38/'cenas.csv').read_bytes(), 'cenas.csv')
    with ZipFile(timeline) as z:
        check(z.read('timeline.sha256') == (work/'tcl-repair-C/repair-C/timeline.sha256').read_bytes(), timeline)
        media = {}
        for line in z.read('timeline.sha256').decode().splitlines():
            sha, file = line.split()
            body = z.read(file)
            check(digest(body) == sha, file)
            if re.fullmatch(r'\d{5}\.ts', file):
                media[int(file[:-3])] = body
    return media, collect


def historical(root, work, collect, media):
    # Artefatos independentes das candidatas anteriores, com a mesma mídia.
    for n in range(32,38):
        version = f'C{n}'
        folder = C38.parents[1]/version/'validacao'
        with (folder/'artefatos.tsv').open() as f:
            item = max((r for r in csv.DictReader(f, delimiter='\t') if r['name']=='tcl-repair-C-long'),
                       key=lambda r: int(r['run']))
        path = root/(item['artifact_id']+'.zip')
        check(digest(path.read_bytes()) == item['sha256'], path)
        with ZipFile(path) as z:
            check(z.read('repair-C-long/timeline.sha256') ==
                  (work/'tcl-repair-C/repair-C/timeline.sha256').read_bytes(), path)
            blocks = z.read('repair-C-long/full/observations.txt').decode().split('sportCase=')[1:]
        for block in blocks:
            case = block.split()[0]
            if case in ('ba', 'aba'):
                for row in collect(block, 'long', 0, version, 0):
                    if row['toB']=='false':
                        yield reverse(row, block, media)


def reverse_match(source_hash, offset, window):
    """Prova offline para TS sintético completo. Sem sequência, URLs ou relógio absoluto."""
    if not 0 <= offset < BLOCK:
        return None
    points = []
    for i in range(len(window)-4):
        parts = window[i:i+5]
        if any(not part or len(part) % 188 or part[0] != 0x47 for part in parts):
            continue
        if digest(b''.join(parts)) == source_hash:
            points.append(i*STEP + offset)
    if len(points) == 1 and len(window)*STEP - points[0] >= 7500:
        return points[0]
    return None


def events(block, name):
    return [dict(re.findall(r'(\w+)=(\S+)', line))
            for line in re.findall(r'\b'+name+r'=[^\n]+', block)]


def reverse(row, block, media):
    # O gerador cria B concatenando cinco arquivos A. Construímos o corpo de
    # origem e a janela publicada. Apenas o avaliador conhece o relógio global.
    old_segment, offset = divmod(int(row['requested']), BLOCK)
    old_first = int(row['old_start'])//STEP + old_segment*5
    parts = [media[old_first+i] for i in range(5)]
    source = b''.join(parts)
    check(len(source) <= 2*1024**2, 'limite de origem')
    first = int(row['new_start'])//STEP
    window = [media[first+i] for i in range(int(row['extent'])//STEP)]
    key = digest(source)
    point = reverse_match(key, offset, window)
    drift = int(row['requested']) - int(row['old'])
    check(point == int(row['equivalent']) + drift, row)
    i = point//STEP - offset//STEP
    changed = window.copy()
    changed[i] = changed[i][:-1]+bytes([changed[i][-1] ^ 1])
    truncated = window.copy()
    truncated[i] = truncated[i][:-188]
    # Rejeitar conteúdo alterado, truncado, repetido, margem insuficiente e janela sem o grupo.
    for negative in [changed, truncated, window+parts, window[i+1:]]:
        check(reverse_match(key, offset, negative) is None, 'falso positivo')
    check(reverse_match(key, BLOCK-7499, parts) is None, "margem insuficiente")
    check(reverse_match(key, BLOCK-7500, parts) == BLOCK-7500, "limite inclusivo")
    t = int(row['t'])
    gets = events(block, 'sportGet')
    check(any(int(q['sportGet']) < t and q['step']=='5' and int(q['clip']) == old_first
              and q['fail']=='false' for q in gets), 'origem não solicitada')
    requests = sorted({int(q['clip']) for q in gets if q['step']=='1'
                       and t < int(q['sportGet']) <= t+int(row['joint'])})
    required = list(range(first+i, first+i+5))
    check(not set(required).intersection(requests), requests)
    return dict(versao=row['version'], caso=row['case'], grupo=f'{required[0]}-{required[-1]}',
                pedidos_ate_av=' '.join(map(str,requests)), ajuste_comando_ms=drift,
                bytes_grupo=len(source), bytes_janela=sum(map(len,window)), alvo_ms=point,
                margem_ms=len(window)*STEP-point, salto_visual_ms=float(row['cmd_jump']),
                erro_distancia_ms=int(row['same_distance_jump']), negativos=5)


def published(row, block):
    # Um mesmo ponto fixo e uma cena avançando a 1x, com as publicações observadas.
    t, scene = int(row['t']), int(row['absolute'])
    points = []
    for p in events(block, 'sportApplied'):
        elapsed = int(p['sportApplied'])-t
        end = int(p['seq'])*BLOCK+int(row['extent'])
        if p['step'] == '5' and elapsed > 0 and end > int(row['new_end']):
            points.append(dict(espera_ms=elapsed, fixa_ms=end-scene, movel_ms=end-scene-elapsed))
    check(len(points) >= 2 and points[0]['fixa_ms'] < 31500 <= points[1]['fixa_ms'], row)
    return points[:2]


def analyze(root, work, media, collect):
    with (C38/'cenas.csv').open() as f:
        rows = list(csv.DictReader(f))
    paired = [r for r in rows if r['source'] in ('ACCA','CAAC') and r['version']=='C38']
    live = [r for r in paired if r['case']=='joint-healthy']
    check(len(rows)==94 and len(paired)==36 and len(live)==12, 'amostra')
    check(sum(r['action']=='verified' for r in paired) == 24, 'controle')
    for r in live:
        margin = int(r['equiv_tail'])
        check(int(r['default_jump']) == margin-45045 and int(r['fail_gets'])==0, r)
        check(int(r['new_end']) - int(r['safe_min']) < int(r['first_A']), r)
    def spread(key):
        nums = [float(r[key]) for r in live]
        return [min(nums), round(median(nums),3), max(nums)]
    summary = {key:spread(key) for key in ['cmd_jump','default_jump','joint','equiv_tail',
                                          'best_safe_exact_jump','first_refresh']}
    summary['segundo_bloco_suficiente'] = sum(int(r['equiv_tail'])+2*BLOCK >= 31500 for r in live)
    results = dict(ida_min_mediana_max_ms=summary, publicacoes={})
    returns = list(historical(root, work, collect, media))
    for tag, version in [('A','C37'), ('C','C38')]:
        text = (work/f'tcl-repair-{tag}-long/repair-{tag}-long/full/observations.txt').read_text()
        blocks = text.split('sportCase=')[1:]
        for row in rows:
            if row['source'] != 'long' or row['version'] != version:
                continue
            block = blocks[int(row['repeat'])]
            check(block.split()[0] == row['case'], row)
            key = version+'_'+row['case']
            if row['toB']=='false':
                returns.append(reverse(row, block, media))
                if tag == 'A':
                    returns[-1]['versao'] = 'C37-controle-C38'
            elif row['case'] in ('joint-healthy','aba'):
                results['publicacoes'][key] = published(row, block)
    check(len(returns)==16, 'voltas')
    with (HERE/'retornos.csv').open('w') as out:
        writer = csv.DictWriter(out, fieldnames=returns[0], lineterminator='\n')
        writer.writeheader()
        writer.writerows(returns)
    (HERE/'cenas.json').write_text(json.dumps(results, indent=2)+'\n')


if __name__ == '__main__':
    if len(sys.argv) != 2 or not __debug__:
        raise SystemExit('Use python3 investigar.py DIRETÓRIO_DOS_ZIPS sem -O')
    with tempfile.TemporaryDirectory() as directory:
        work = Path(directory)
        root = Path(sys.argv[1])
        analyze(root, work, *audit(root, work))
