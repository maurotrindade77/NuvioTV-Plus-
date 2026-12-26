"""Mede cobertura separada de qualidade, inclusive em trocas e falhas com HTTP 200."""
import json
import re
import sys
from pathlib import Path


def require(ok, why):
    if not ok:
        raise ValueError(why)


def rows(chunk, name):
    return [dict(re.findall(r'(\w+)=(\S+)', line))
            for line in re.findall(r'\b' + name + r'=[^\n]+', chunk)]


def quality(ticks):
    # Report independent outcomes. Never substitute prior or renderer for input.
    return dict(samples=len(ticks),
                speed_errors=sum(t['speed'] != '1.0' for t in ticks),
                unknown=sum(t['resolution'] == 'nullxnull' for t in ticks),
                lower_or_other=sum(t['resolution'] not in ('1920x1080', 'nullxnull') for t in ticks),
                renderer_unknown=sum(t.get('renderer') in (None, '0x0') for t in ticks),
                renderer_other=sum(t.get('renderer') not in (None, '0x0', '1920x1080') for t in ticks),
                video_unknown=sum(t['frames'] == 'null' for t in ticks),
                audio_unknown=sum(t['audio'] == 'null' for t in ticks),
                video_zero=sum(t['frames'] == '0' for t in ticks))


def review(chunk):
    ticks = rows(chunk, 'sportTick')
    name = chunk.split()[0]
    last = {}
    for t in ticks:
        key = (t['visit'], t['id'], t['generation'])
        old = last.get(key)
        require(t['prior'] == (old['resolution'] if old else 'null'), 'inherited attempt ' + name)
        age = int(t['sportTick']) - int(old['sportTick']) if old else 'null'
        require(t['priorAge'] == str(age), 'age ' + name)
        if re.fullmatch(r'[1-9]\d*x[1-9]\d*', t['resolution']):
            last[key] = t
    active = [t for t in ticks if t['playing'] == 'true']
    q = quality(active)
    require(q['samples'] > q['unknown'], 'no coverage ' + name)
    require(q['speed_errors'] == q['lower_or_other'] == q['renderer_other'] == 0, (name, q))
    require(any(t['frames'].isdigit() and int(t['frames']) > 0 for t in active), name + ' video')
    require(any(t['audio'].isdigit() and int(t['audio']) > 0 for t in active), name + ' audio')
    return q


def controls():
    normal = dict(speed='1.0', resolution='1920x1080', renderer='1920x1080', frames='1', audio='1',
                  prior='1920x1080')
    mixed = [normal, dict(normal, resolution='nullxnull', frames='null'),
             dict(normal, resolution='1280x720'), dict(normal, speed='0.9', frames='0'),
             dict(normal, renderer='1280x720', audio='null')]
    q = quality(mixed)
    require(all(q[k] == 1 for k in ('unknown', 'lower_or_other', 'speed_errors', 'video_zero',
                                   'renderer_other', 'video_unknown', 'audio_unknown')), q)
    require(quality(mixed[1:2])['speed_errors'] == 0, 'missing data treated as speed')
    require(quality(mixed[2:3])['unknown'] == 0, '720p hidden')
    try:
        review('bad sportTick=1 visit=0 id=2 generation=3 prior=1920x1080 priorAge=10')
    except ValueError as e:
        require('inherited' in str(e), e)
    else:
        raise AssertionError('crossed attempt')


if __name__ == '__main__':
    controls()
    if len(sys.argv) == 1:
        print('720p, ausência, zero, velocidade, renderer e isolamento verificados')
        sys.exit()
    root = Path(sys.argv[1])
    summary = {}
    for path in sorted(root.glob('tcl-repair-*/repair-*/full/observations.txt')):
        if path.parent.parent.name.endswith('-audit'):
            continue  # Separate 110 s runs are covered by contraprova.py.
        cases = path.read_text().split('sportCase=')[1:]
        scores = [review(case) for case in cases]
        key = str(path.parent.parent.relative_to(root))
        summary[key] = {k:sum(q[k] for q in scores) for k in scores[0]}
        summary[key]['incomplete_input'] = [case.split()[0] for case, q in zip(cases, scores) if q['unknown']]
    require(len(summary) == 12, 'expected 2 regular + 2 extended + 8 paired legs')
    print(json.dumps(summary, indent=2))
