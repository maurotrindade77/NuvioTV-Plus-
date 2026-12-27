"""Recalcula os totais publicados usando apenas os dados pequenos da branch."""
from collections import Counter
import csv
import json
from pathlib import Path
from statistics import median

root = Path(__file__).resolve().parent
rounds = (root/'primeira', root/'segunda')


def read_csv(path):
    with path.open() as stream:
        return list(csv.DictReader(stream))


def check(condition, label):
    if not condition:
        raise ValueError(label)


def summarize():
    groups = {}
    for version in ('C39', 'C40'):
        groups[version] = {}
        for scenario in ('ab-delayed', 'ab-shared', 'joint-healthy'):
            rows = [row for folder in rounds for row in read_csv(folder/'trocas.csv')
                    if row['case'] == scenario and row['version'] == version]
            check(len(rows) == 24, (version, scenario))
            markers = [float(row['marker_delta_ms']) for row in rows]
            groups[version][scenario] = dict(
                n=len(rows), verified=sum(row['verified'] == 'True' for row in rows),
                median_marker_ms=round(median(markers), 3),
                ahead_over_1s=sum(d > 1000 for d in markers),
                back_over_1s=sum(d < -1000 for d in markers))
    changes = []
    runs = {}
    for folder in rounds:
        data = read_csv(folder/'cenas.csv')
        check(Counter(row['version'] for row in data) == {'C39':49,'C40':49}, folder)
        differences = read_csv(folder/'diferencas.csv')
        check(len(differences) == 36 and all(int(d['c40'])-int(d['c39']) == int(d['delta'])
                                             for d in differences), folder)
        changes.extend(int(row['delta']) for row in differences)
        audit = json.loads((folder/'contraprova.json').read_text())
        checks = {}
        for case in ('ba-proof', 'ba-clock'):
            row, = [item for item in audit['C40']['results'] if item['case'] == case]
            check(row['actions'] == (['verified'] if case == 'ba-proof' else []), case)
            checks[case] = row['marker_delta_ms']
        quality = Counter()
        samples = list(json.loads((folder/'qualidade.json').read_text()).values())
        samples.extend(case['quality'] for app in audit.values() for case in app['results'])
        for sample in samples:
            quality.update({key:value for key,value in sample.items() if isinstance(value,int)})
        boots = json.loads((folder/'reinicio.json').read_text())
        check(len(boots) == 6 and all(b['exit_reason'] == 'NONE' for b in boots), folder)
        # Preserve the additional startup time granted by Android. Any unrecognized incident fails.
        extensions = {b['case']:b['incidents'] for b in boots if b['incidents']}
        expected = {} if folder.name == 'primeira' else {
            'tcl-upgrade-ASK-false': {'startup_extensions': [dict(ms=15669, extra_ms=8017)]}
        }
        check(extensions == expected, (folder, extensions))
        runs[folder.name] = dict(switches=len(data), returns_ms=checks, quality=quality, startup=extensions,
                                 migrations=len(boots), max_bound_to_attach_ms=max(b['bound_to_attach_ms'] for b in boots))
    return dict(groups=groups, runs=runs, pairs=len(changes), median_difference_ms=median(changes),
                slower=sum(d > 0 for d in changes))


if __name__ == '__main__':
    print(json.dumps(summarize(), indent=2))
