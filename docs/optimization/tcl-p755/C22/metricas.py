"""Resumos dos ensaios sintéticos. Cada linha mantém cenário, versão e modo de coleta."""
import csv
import math
from collections import defaultdict
from pathlib import Path
from statistics import median

folder = Path(__file__).resolve().parent
values = defaultdict(list)


def rows(name):
    with (folder / (name + ".csv")).open(encoding="utf-8") as source:
        yield from csv.DictReader(source)


def sample(scenario, edition, row, keys):
    for key in keys.split():
        if row.get(key):
            values[scenario, edition, key].append(float(row[key]))


for row in rows("navigation"):
    if row["round"].startswith("panel-selector-"):
        sample("focus-" + row["selector"], "C", row,
               "keyToDrawMs keyToIdleMs composeNs projectNs slow pssKiB")
for row in rows("panels"):
    sample("panels", row["round"][-1], row, "panelMs historyMs flowMs cpuMs pssKiB")
for row in rows("live"):
    sample(row["mode"], row["round"][-1], row,
           "pssMedian pssMax pssDelta cpuPerS interruptedMs dropped minAhead rendered audio")
for row in rows("windows"):
    group = row["round"].split("/")[0]
    batch = group + "-" + row["code"]
    if "retry" in row["round"]:
        batch += "-retry"
    sample(batch, row["round"][-1], row,
           "resumeMs observeMs frameMs readyMs playingMs audioClockMs attempts frames audioBuffers")
for row in rows("openings"):
    if row["condition"] == "cold":
        group = "cold-index0" if row["index"] == "0" else "cold-other"
        sample(group, row["round"][-1], row, "frame firstAudioMs")
for row in rows("ranges"):
    if row["parallelSeekMs"]:
        sample("range-direct-" + row["direct"], row["round"][-1], row,
               "parallelSeekMs count requests")
starts = {}
for row in rows("vod"):
    key = row["trial"], row["content"], row["mode"]
    if row["phase"] == "before":
        starts[key] = int(row["t"])
    if row["phase"] in ("resumed", "stable") and key in starts:
        row["fromBeforeMs"] = str(int(row["t"]) - starts[key])
        sample("-".join(key[1:]) + "-" + row["phase"], row["trial"][-1], row,
               "fromBeforeMs mainMs logged406")
with (folder / "metricas.csv").open("w", encoding="utf-8") as stream:
    writer = csv.writer(stream, lineterminator="\n")
    writer.writerow(["scenario", "edition", "metric", "n", "min", "median", "max", "p95"])
    for key, group in sorted(values.items()):
        ordered = sorted(group)
        n = len(group)
        p95 = ordered[math.ceil(n * .95) - 1] if n >= 20 else ""
        writer.writerow([*key, n, ordered[0], round(median(group), 4), ordered[-1], p95])
