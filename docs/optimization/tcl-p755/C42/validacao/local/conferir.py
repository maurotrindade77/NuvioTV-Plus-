"""Confere as duas rodadas de referência e o laboratório HTTPS da C42 sem usar rede."""
import csv
import json
from collections import Counter, defaultdict
from pathlib import Path
from statistics import median

def series(file, extra):
    data=defaultdict(list)
    with (Path(__file__).parent / file).open() as source:
        rows=list(csv.DictReader(source))
    for case in rows:
        data[case['mode']].append(case)
        assert int(case['review_calls']) <= 12 and int(case['review_bytes']) <= 2097152
        assert int(case['loader_calls']) <= 6
        if case['status']=='CONFIRMED':
            assert case['target']==case['expected'] and case['mode']!='corrupt'
        else:
            assert not case['target']
    assert len(data)==(12 if extra else 8)
    for name,group in data.items():
        assert {(c['round'],c['case']) for c in group}=={(r,c) for r in ('primeira','segunda') for c in ('ba','aba')}
        assert len(group)==4
    if extra:
        for name in ('multi','other-origin','query','loop'):
            assert all(c['review_calls']=='1' and c['status']=='VARIANT' for c in data[name])
        for name in ('multi','other-origin','query','loop','late','insufficient','mutable'):
            assert all(c['loader_calls']=='0' and c['status']!='CONFIRMED' for c in data[name])
        for name in ('direct','master','publication'):
            assert all(c['target']==c['expected'] for c in data[name])
        assert all(c['status']=='MISMATCH' for c in data['corrupt'])
    return dict(rows=len(rows),counts=Counter(x['status'] for x in rows),
                max_review_bytes=max(int(x['review_bytes']) for x in rows),
                max_review_calls=max(int(x['review_calls']) for x in rows),
                modes={mode:dict(status=Counter(x['status'] for x in group),
                                 median_ms=median(int(x['review_ms']) for x in group))
                       for mode,group in data.items()})

if __name__=='__main__':
    print(json.dumps({file:series(file,file=='resultados.csv')
           for file in ['controle41.csv','candidata42.csv','resultados.csv']},indent=2))
