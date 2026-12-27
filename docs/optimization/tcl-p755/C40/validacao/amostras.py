"""Tempos desde a troca, saltos e marcadores legíveis. Percentil por posto superior."""
import csv
import json
from math import ceil
from pathlib import Path
from statistics import median

root = Path(__file__).resolve().parent
def read(name):
    for lab in ('primeira','segunda'):
        with (root/lab/(name+'.csv')).open() as f:
            for row in csv.DictReader(f):
                yield dict(row, lab=lab)


def stats(rows, key):
    values = sorted(float(row[key]) for row in rows if row[key])
    if not values:
        return dict(n=0)
    return dict(n=len(values), min=values[0], median=round(median(values),3),
                p95=values[ceil(.95*len(values))-1], max=values[-1])


def report():
    result = {}
    for edition in ('C39','C40'):
        screens = [r for r in read('tela') if r['version']==edition]
        if len(screens)!=24:
            raise ValueError(edition)
        screen = {k:stats(screens,k) for k in ('frame','audio','play','joint','loading_off',
                                                 'first_begin','first_end','first_delta')}
        screen.update(samples=sum(int(r['samples']) for r in screens),
                      readable=sum(int(r['readable']) for r in screens),
                      before_joint=sum(int(r['before_joint'])>0 for r in screens),
                      first_back=sum(float(r['first_delta']) < -1000 for r in screens if r['first_delta']))
        result[edition] = dict(screen=screen)
        for case in ('ab-delayed','ab-shared','joint-healthy'):
            rows = [r for r in read('cenas') if r['version']==edition and
                    r['case']==case and r['source'] in ('ACCA','CAAC')]
            if len(rows)!=24:
                raise ValueError((edition,case))
            result[edition][case] = {k:stats(rows,k) for k in
                ('joint','cmd_jump','visual_jump','pre_age','post_age','first_surface','first_surface_jump',
                 'equiv_tail','safe_min','best_safe_exact_jump')}
    pairs = list(read('diferencas'))
    result['pairs'] = {key:stats([r for r in pairs if key in r.values() or key=='all'],'delta')
                       for key in ('all','ACCA','CAAC','primeira','segunda','ab-delayed','ab-shared','joint-healthy')}
    return result


if __name__=='__main__':
    print(json.dumps(report(),indent=2))
