"""Diferenças pareadas por etapa e comparação com a variação dentro da mesma versão."""
from collections import defaultdict
from statistics import median
from pathlib import Path
import csv, json, sys

def distribution(values):
    values = sorted(values)
    if not values:
        return None
    center = median(values)
    return dict(n=len(values),median=center,positive=sum(x>0 for x in values),
        mad=median(abs(x-center) for x in values),absolute_median=median(abs(x) for x in values),
        minimum=min(values),maximum=max(values))

def compare(file, before, after):
    groups=defaultdict(dict)
    for row in csv.DictReader(file.open()):
        tag=row['version']
        leg=int(row['leg'])
        label=row['order']
        pair=leg//2
        k=(label,pair,row['case'],row['repeat'])
        if tag in groups[k] or tag!={'A':before,'C':after}[label[leg]]:
            raise ValueError(k)
        def ms(field):
            return int(row[field]) if row[field] else None
        player,frame,audio,both=map(ms,['player_seen_ms','first_frame_ms','audio_clock_ms','joint_ms'])
        groups[k][tag]=dict(player_ms=player,frame_ms=frame,audio_ms=audio,joint_ms=both,
            frame_after_player_ms=frame-player if player is not None and frame is not None else None,
            joint_after_frame_ms=both-frame if frame is not None else None,
            position_ms=ms('position_delta_ms'),drop=ms('drop_peak'),requests=ms('segment_gets'))
    if len(groups)!=36 or not all(set(v)=={before,after} for v in groups.values()):
        raise ValueError(file)
    output={}
    for scope in ['total','ACCA','CAAC','AC','CA','ab-delayed','ab-shared','joint-healthy']:
        selected=[v for (order,p,case,_),v in groups.items()
                  if scope in ('total',order,order[2*p:2*p+2],case)]
        output[scope]={}
        for field in selected[0][before]:
            data=[(v[before][field],v[after][field]) for v in selected
                  if v[after][field] is not None and v[before][field] is not None]
            if data:
                output[scope][field]=dict(before=median(x for x,y in data),after=median(y for x,y in data),
                                           paired=distribution(y-x for x,y in data))
    output["repeatability_ms"]={tag:distribution(groups[(order,1,case,r)][tag]["joint_ms"]-v[tag]["joint_ms"]
                   for (order,p,case,r),v in groups.items() if p==0) for tag in [before,after]}
    return output
if __name__=='__main__':
    root=Path(__file__).resolve().parent
    control=root.parents[1]/'C36/validacao/trocas.csv'
    result={'C35_C36':compare(control,'C35','C36')}
    if len(sys.argv)>1:
        result['C36_C37']=compare(Path(sys.argv[1]),'C36','C37')
    print(json.dumps(result,indent=2))
