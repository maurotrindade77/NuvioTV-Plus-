"""Recalcula a passagem visual desde a primeira imagem, sem excluir tentativas anteriores."""
import csv
from pathlib import Path
from statistics import median
from collections import defaultdict

here = Path(__file__).resolve().parent
def measurements(folder, mode):
    def read(name):
        with (folder / (name + ".csv")).open(encoding="utf-8") as src:
            return list(csv.DictReader(src))
    groups = defaultdict(list)
    for row in read("travessias"):
        if row["trial"] == "stuck-" + mode:
            groups[row["case"]].append(row)
    results = []
    for row in read("stagnation"):
        if row["round"] != "stuck-" + mode + "-full":
            continue
        events = sorted(groups[row["case"]],key=lambda x: int(x["t"]))
        last = events[-1] if events else {}
        beyond = last.get("beyondAt")
        wait = int(beyond) - int(events[0]["t"]) if beyond else None
        diff = int(beyond) - int(row["beyond"]) if beyond and int(row["beyond"]) >= 0 else None
        results.append(dict(edition=folder.name,mode=mode,case=row["case"],fault=row["fault"],
            reopens=row["reopens"],images=len(events),firstToBeyond=wait,
            lastToBeyond=last.get("waitMs"),afterTemporal=diff,advance=row["advanced"]))
    assert len(results)==48
    return results

rows = []
for folder, mode in ((here.parent/"C21","C"),(here,"A"),(here,"C")):
    if not (folder/"travessias.csv").is_file():
        continue
    batch = measurements(folder,mode)
    rows.extend(batch)
    for cause in ("origin","proxy","stale","discontinuity","restamped","permanent"):
        group = [x for x in batch if x["fault"]==cause]
        print(folder.name,mode,cause,len(group),end=" ")
        for metric in ("firstToBeyond","lastToBeyond","afterTemporal"):
            values = [int(x[metric]) for x in group if x[metric] not in ("",None)]
            print(metric,len(values),[min(values),median(values),max(values)] if values else [],end=" ")
        print()
with (here/"recalculo.csv").open("w",encoding="utf-8") as stream:
    writer = csv.DictWriter(stream,fieldnames=list(rows[0]),lineterminator="\n")
    writer.writeheader()
    writer.writerows(rows)
