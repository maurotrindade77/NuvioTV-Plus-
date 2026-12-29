"""Medianas pareadas e separadas por ordem de execução. Nenhum relógio de parede."""
from collections import Counter
import csv
import json
from pathlib import Path
from statistics import median
import sys

def stats(values):
    return dict(n=len(values), median_ms=round(median(values),3), p90_ms=sorted(values)[(9*len(values)-1)//10],
                min_ms=round(min(values),3),max_ms=round(max(values),3))

def report(file,control,candidate):
    with file.open() as f:
        rows=list(csv.DictReader(f))
    size=72 if file.name=="replica.csv" else 98
    if len(rows)!=size or Counter(x['version'] for x in rows)!={control:size//2,candidate:size//2}:
        raise ValueError(file)
    def summary(case,order=None):
        subset=[x for x in rows if x['case']==case and x['source'] in ('ACCA','CAAC')
                and (order is None or x['source']==order)]
        groups={}
        for x in subset:
            key=(x['source'],int(x['leg'])//2,int(x['repeat']))
            groups.setdefault(key,{})[x['version']]=x
        assert len(subset)==2*len(groups) and len(groups)==(6 if order else 12)
        result={}
        for name in (control,candidate):
            a=[pair[name] for pair in groups.values()]
            result[name]=dict(verified=sum(x['action']=='verified' for x in a),
                  joint=stats([int(x['joint']) for x in a]),
                  scene=stats([float(x['visual_jump']) for x in a]),
                  tail=stats([int(x['equiv_tail']) for x in a]),
                  margin=stats([int(x['safe_min']) for x in a]))
        diff=[int(pair[candidate]['joint'])-int(pair[control]['joint']) for pair in groups.values()]
        result.update(difference_of_medians_ms=result[candidate]['joint']['median_ms']-result[control]['joint']['median_ms'],
                      paired_difference=stats(diff),slower=sum(d>0 for d in diff))
        return result
    summary_by_case={mode:{order or 'combined':summary(mode,order) for order in (None,'ACCA','CAAC')}
                     for mode in ('ab-delayed','ab-shared','joint-healthy')}
    summary_by_case['separate_returns']=[{k:x[k] for k in ('version','case','hop','visual_jump','joint','action')}
        for x in rows if x['toB']=='false' and x['case'] in ('ba','aba','ba-proof','ba-clock')]
    return summary_by_case

if __name__=='__main__':
    here=Path(__file__).resolve().parent
    previous=Path(sys.argv[1]) if len(sys.argv)>1 else here.parents[1]/'C45/validacao/cenas.csv'
    result={'C44-C45':report(previous,'C44','C45')}
    if (here/'cenas.csv').is_file():result['C45-C46']=report(here/'cenas.csv','C45','C46')
    if (here/'replica.csv').is_file():result['C45-C46-replica']=report(here/'replica.csv','C45','C46')
    print(json.dumps(result,indent=2))
