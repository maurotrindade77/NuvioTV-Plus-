"""Amostras da tela composta no teste sintético. Todos os tempos são relativos ao comando."""
import csv
from pathlib import Path
import re
import sys

from revisoes import BASE, revisions

root, out = map(Path, sys.argv[1:])
tree, candidate, run = revisions(root)


def events(chunk, label):
    for text in re.findall(r'\b'+label+r'=[^\n]+', chunk):
        yield dict(re.findall(r'(\w+)=(\S+)', text))


def measure(chunk):
    cmd, = events(chunk, 'sportSwitch')
    t = int(cmd['sportSwitch'])
    point = int(cmd['absolute'])
    def time(key, predicate=lambda r: True):
        return next((int(r[key])-t for r in events(chunk, key) if int(r[key]) > t and predicate(r)), None)

    both = time('sportBoth')
    if both is None:
        raise ValueError('Sem avanço conjunto')
    shots = list(events(chunk, 'screenAt'))
    timeline = [(int(s['screenAt'])-t, int(s['end'])-t, int(s['frame'])) for s in shots]
    if not all(600 <= begin <= 4400 and begin <= end for begin, end, _ in timeline):
        raise ValueError('Amostra fora do intervalo')
    markers = [(begin, end, frame) for begin, end, frame in timeline if frame >= 0]
    first, last, value = markers[0] if markers else (None, None, None)
    return dict(
        frame=time('sportFrame'), audio=time('sportClock'),
        play=time('sportPlaying', lambda r: r['active']=='true'), joint=both,
        loading_off=time('sportCover', lambda r: r['loading']=='false'),
        samples=len(shots), readable=len(markers), before_joint=sum(end < both for _, end, _ in markers),
        first_begin=first, first_end=last,
        first_delta=round(value*1001/24-point, 2) if value is not None else None,
        absolute=point, readings=' '.join(f'{b}/{e}/{v}' for b,e,v in timeline))


rows = []
for order in ('ACCA','CAAC'):
    for leg, tag in enumerate(order):
        folder = root / ('tcl-repair-'+order) / f'repair-{tag}-p{leg}'
        expected = BASE if tag == 'A' else candidate
        if (folder/'revision.txt').read_text().strip() != expected:
            raise ValueError(folder)
        blocks = (folder/'full/observations.txt').read_text().split('sportCase=')[1:]
        for i, block in enumerate(blocks):
            if block.split()[0]=='ab-delayed':
                rows.append(dict(order=order, leg=leg, repeat=i//3, version='C39' if tag=='A' else 'C40',
                                 **measure(block)))
if len(rows)!=24:
    raise ValueError('Contagem de trocas')
with (out/'tela.csv').open('w') as f:
    writer=csv.DictWriter(f, fieldnames=list(rows[0]), lineterminator='\n')
    writer.writeheader()
    writer.writerows(rows)
