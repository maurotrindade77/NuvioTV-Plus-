"""Variabilidade do próprio controle e dispersão das diferenças emparelhadas."""
import csv
import json
from pathlib import Path
import runpy
from statistics import median
import sys
from qualidade import require

directory = Path(__file__).parent
series = runpy.run_path(directory/'conferir-tv.py')['series']
control = '5f47775ae8820f883f46441ae9de8c21ee380075'
one, two = [series(Path(root), 'repair-A', control, 1116) for root in sys.argv[1:]]
require(one[0] == two[0] and list(one[1]) == list(two[1]), 'A/A')
repeats = {}
for case, first in one[1].items():
    if first['switch_delta_ms'] is not None:
        repeats[case] = [first['worst_gap_ms'],two[1][case]['worst_gap_ms']]
require(len(repeats) == 7, 'switches')
with (directory/'trocas.csv').open() as file:
    rows = list(csv.DictReader(file))
with (directory/'diferencas.csv').open() as file:
    differences = list(csv.DictReader(file))
def stats(values):
    m = median(values)
    return dict(n=len(values),low=min(values),median=m,high=max(values),mad=median(abs(x-m) for x in values))
results = {}
for case in ('ab-delayed','ab-shared','joint-healthy','total'):
    values = [int(x['delta']) for x in differences if case=='total' or x['case']==case]
    a = {(x['order'],x['case'],x['repeat'],x['leg']):int(x['joint_ms']) for x in rows
         if x['version']=='C31' and (case=='total' or x['case']==case)}
    aa = []
    for (order,k,repeat,leg),value in a.items():
        if int(leg)<2:
            other = a[(order,k,repeat,str(order.rindex('A')))]
            aa.append(other-value)
    require(len(aa)*2 == len(values), 'A/A pairs')
    results[case] = dict(c31_second_minus_first_ms=stats(aa),c32_minus_c31_ms=stats(values))
print(json.dumps(dict(worst_gap_same_version_ms=repeats,paired_joint_variation=results),indent=2))
