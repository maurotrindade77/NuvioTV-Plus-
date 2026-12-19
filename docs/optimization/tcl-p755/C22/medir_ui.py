"""Mede os PNGs originais do laboratório, sem editar as imagens. Requer Pillow e NumPy."""
from pathlib import Path
import csv
import itertools
import numpy as np
from PIL import Image

base = Path(__file__).resolve().parent
rows = []
for build, folder in [('C21', 'controle-ui'), ('C22', 'ui')]:
    for f in sorted((base / folder).glob('panel-selector-*/*.png')):
        _, surface, state = f.stem.split('-')
        if state not in ('all', 'distant'):
            continue
        _, _, size, font, *rest = f.parent.name.split('-')
        height = int(size)
        density = 2.0 if height == 1080 else 213 / 160
        width = dict(INITIAL=548, CURRENT=488, EPISODE=472)[surface] * density
        # Modal height of a complete synthetic 1080p/POB card, including its internal spacing.
        card = {(720, 'standard'): 81, (720, 'large'): 97,
                (1080, 'standard'): 122, (1080, 'large'): 146}[height, font]
        image = np.array(Image.open(f))[:, :, :3]
        assert image.shape[:2] == (height, height*16//9)
        # The horizontal projection of the solid graphite area excludes the headings.
        mask = (image[:, :, 0] == 30) & (image[:, :, 1] == 39) & (image[:, :, 2] == 49)
        ix = np.flatnonzero(mask.sum(axis=1) > width * .45)
        bands = []
        for _, grp in itertools.groupby(enumerate(ix), key=lambda t: t[0]-t[1]):
            group = [int(i) for k, i in grp]
            a, b = group[0], group[-1] + 1
            if b-a < height/50:
                continue
            x = np.flatnonzero(mask[a:b].sum(axis=0) > (b-a)*.25)
            if len(x) and x[-1]-x[0]+1 >= width-4:
                bands.append((a, b, int(x[-1]-x[0]+1)))
        # Cards are consecutive, separated by the same 5 dp gap on both versions.
        last = len(bands)-1
        while last > 0 and abs(bands[last][0] - bands[last-1][1] - 5*density) < 2:
            last -= 1
        cards = bands[last:]
        assert len(cards) >= 2 and max(b-a for a,b,w in cards) == card, (f, cards)
        rows.append(dict(build=build, size=size, font=font, rtl='rtl' in rest,
                         surface=surface, state=state, width=cards[0][2],
                         firstBandY=cards[0][0], fullHeight=card,
                         complete=sum(b-a == card for a,b,w in cards),
                         bands=' '.join(f'{a}-{b}' for a,b,w in cards)))
if rows:
    with (base/'geometria.csv').open('w') as stream:
        table = csv.DictWriter(stream, fieldnames=rows[0], lineterminator='\n')
        table.writeheader()
        table.writerows(rows)
    print(len(rows), 'capturas medidas')
