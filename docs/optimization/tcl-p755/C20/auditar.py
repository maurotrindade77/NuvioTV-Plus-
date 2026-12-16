"""Valida os recibos de teste reduzidos sem usar dados da TV nem depender de rede."""
import collections
import csv
import gzip
import math
from pathlib import Path
import re
from statistics import median
import xml.etree.ElementTree as ET

root = Path(__file__).parent
control = "0f57e118f6e3a5b9816285456e9ddbc0df67a770"
candidate = "602b5535c86d349650cb0c1c6253e39ff72ccf0b"


def read(file, folder=root):
    with (folder / (file + ".csv")).open() as f:
        return list(csv.DictReader(f))


def selected(rows, mode):
    return [row for row in rows if row["round"].endswith("-"+mode)]


def summary(file, tests, skipped):
    xml = ET.parse(root / file)
    cases = list(xml.iter("testcase"))
    assert len(cases) == tests and len({(t.get("classname"), t.get("name")) for t in cases}) == tests
    assert sum(t.find("skipped") is not None for t in cases) == skipped
    assert not list(xml.iter("failure")) and not list(xml.iter("error"))
    assert all(s.get("revision") == candidate for s in xml.iter("testsuite"))
    print(file, tests-skipped, "aprovados,", skipped, "ignorados")


summary("debug.xml", 3992, 1)
summary("release.xml", 443, 0)
xml = ET.parse(root / "android.xml")
outcomes = collections.Counter()
methods = set()
for suite in xml.iter("testsuite"):
    trial, rev = suite.get("trial"), suite.get("revision")
    for case in suite:
        key = case.get("classname"), case.get("name")
        if trial == "vod-A":
            assert rev == control
            if len(case):
                assert key[1] == "c17MovieParallel"
                outcomes["timeout inicial"] += 1
            continue
        assert not len(case)
        methods.add(key)
        outcomes[rev] += 1
assert outcomes == {control:102, candidate:173, "timeout inicial":1}
assert len(methods) == 86
print("Android TV, seleção final", outcomes[control], "+", outcomes[candidate], "em", len(methods), "métodos")
media = collections.defaultdict(set)
for row in read("media"):
    media[row["file"]].add(row["sha256"])
assert len(media) == 22 and all(len(hashes)==1 for hashes in media.values())
for row in read("installed"):
    letter = row["mode"]
    active = letter in "AC"
    assert row["enabled"] == row["persisted"] == str(active).lower()
    assert row["revision"] == (control if letter in "AB" else candidate)
    assert row["code"] == ("1104" if letter in "AB" else "1105")
for state in ["true", "false"]:
    samples = [r for r in read("upgrades") if r["persisted"] == state]
    assert sorted(r["upgrade"] for r in samples) == ["reopen", "seed", "update"]
    for r in samples:
        assert (r["actual"], r["count"], r["bytes"]) == (state, "10", "11000")
        assert r["schema"] == ("1" if r["upgrade"] == "seed" else "2")

with gzip.open(root/"events.txt.gz", "rt") as file:
    lines = file.read().splitlines()
for letter in "ABCD":
    active = letter in "AC"
    runs = selected(read("live"), letter)
    hour, = [r for r in runs if r["mode"]=="hour"]
    assert int(hour["elapsed"]) >= 3660000 and hour["interruptedMs"] == hour["hits"] == "0"
    completions = sum(int(re.search(r"bytes=(\d+)", l)[1]) for l in lines
                      if l.startswith("hour-"+letter+" ") and "complete=" in l)
    if active:
        assert int(hour["bytes"]) == int(hour["initialBytes"]) + completions
    else:
        assert all(r["bytes"] == "0" for r in runs)
    print(letter, "hora", hour["elapsed"], "ms,", completions, "B concluídos pelo observador tardio")
    blocks = [r for r in runs if r["mode"]=="block"]
    assert len(blocks)==8
    assert all(int(r["elapsed"])>=300000 and r["interruptedMs"]=="0" for r in blocks)
    assert all(int(r["bytes"])==(17963517 if active else 0) for r in blocks)
    assert sum(int(r["dropped"]) for r in blocks)==1
    if letter in "CD":
        assert all(r["transactions"] == ("12" if active else "0") for r in blocks)
    assert len([r for r in runs if r["round"].startswith("stress-")])==12
    panels = selected(read("panels"), letter)
    assert len(panels)==8 and all(int(r["items"])==int(active) for r in panels)
    windows = selected(read("windows"), letter)
    assert len(windows)==8 and sum(r["code"]=="1002" for r in windows)==4
    for w in windows:
        assert int(w["frames"])>0 and int(w["audioBuffers"])>0 and int(w["observeMs"])>=30000
        assert w["lookups"]=="0" and w["sameInstance"]=="true"
        assert (w["attempts"],w["fast"]) == (("2","1") if w["code"]=="1002" else ("1","0"))
        assert int(w["meterAttempts"])==(int(w["attempts"]) if active else 0)
    for row in read("vod"):
        if row["trial"]!=("vod-retry-A" if letter=="A" else "vod-"+letter):
            continue
        if row["mode"]=="persistent" and row["phase"]=="after-refusal":
            assert abs(int(row["saved"])-691000)<1000 and int(row["position"])==462000
        if not active:
            assert row["mediaBytesRead"]=="0"

for folder in (root, root/"contraprova"):
    if not folder.exists():
        continue
    for letter in "ABCD":
        rows = selected(read("openings",folder),letter)
        assert len(rows)==144 and all(r["lost"]==r["stalls"]=="0" for r in rows)
        assert all(int(r["served"])>0 and int(r["mediaBytes"])==(int(r["served"]) if letter in "AC" else 0)
                   for r in rows)
        assert len({r["round"] for r in rows})==6
        for trial in {r["round"] for r in rows}:
            counts = collections.Counter(r["condition"] for r in rows if r["round"]==trial)
            assert counts=={"cold":10,"warm":10,"shared":2,"distinct":2}
        for name in ("cold", "warm", "shared", "distinct"):
            group = [r for r in rows if r["condition"] == name]
            stats, = [s for s in read("stats",folder) if s["scenario"]==name and s["edition"]==letter]
            for key in ("frame","playing","ready","firstAudioMs"):
                values = sorted(int(r[key]) for r in group)
                assert (median(values),values[math.ceil(len(values)*.95)-1],values[-1]) == (
                    float(stats[key]),float(stats[key+"P95"]),float(stats[key+"Worst"]))
        print(folder.name,letter,"aberturas",len(rows),"descartes",sum(int(r["dropped"]) for r in rows))
print("Conferência concluída.")
