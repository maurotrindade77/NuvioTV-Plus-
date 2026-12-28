"""Verifica os registros locais da comparação, sem a mídia ou acesso à rede."""
import csv
import json
import statistics as st
from pathlib import Path
from collections import Counter

def read(name, total):
    with Path(__file__).with_name(name+'.csv').open() as f:
        rows = list(csv.DictReader(f))
    assert len(rows) == total
    return rows

def compare():
    old, new = [read("capturas"+v,140) for v in ("42","43")]
    columns = ["k","mode","j","target","short","skip"]
    for a,b in zip(old,new,strict=True):
        assert all(a[k]==b[k] for k in columns)
        if a["target"]!="null":
            assert a["origin"]=="false" and b["origin"]==b["pts"]=="true"
            assert b["audit"]=="UNIQUE"
        if b["mode"]=="cut":
            assert b["origin"]=="false"
        if b["mode"]=="bad":
            assert b["audit"]!="UNIQUE"
    successes = [x for x in new if x["target"]!="null"]
    assert len(successes)==22
    before, after = [read("voltas"+v,110) for v in ("42","43")]
    expected = {"ok":"CONFIRMED","slide":"CONFIRMED","cancel":"CANCELLED",
                "expire":"EXPIRED","tamper":"MISMATCH"}
    for a,b in zip(before,after,strict=True):
        assert all(a[k]==b[k] for k in ("group","mode","index","condition"))
        assert a["decision"]=="NO_ORIGIN" and expected[b["condition"]]==b["decision"]
    assert Counter(x["condition"] for x in after)=={k:22 for k in expected}
    return dict(original_scenarios=len(new),forward_matched=len(successes),
                retained_C42=0,retained_C43=len(successes),
                C42=Counter(r["decision"] for r in before),
                C43=Counter(r["decision"] for r in after))

def boundary():
    rows=read("fronteira",192)
    valid=[]
    for r in rows:
        assert not r["first_ms"] and not r["second_ms"]
        if r["control"]!="clean":
            assert not r["final_ms"]
            continue
        target=int(r["final_ms"])
        assert 150150-target==int(r["tail_ms"])>=31500
        assert int(r["scene_ms"])-target==int(r["remaining_ms"])>=0
        assert target-int(r["current_ms"])==int(r["gain_ms"])>=2000
        valid.append(r)
    assert len(valid)==24 and len({(x["group"],x["offset_ms"]) for x in rows})==24
    def stats(k):
        data=[int(x[k]) for x in valid]
        return [min(data),st.median(data),max(data)]
    return dict(issued=len(valid),controls=len(rows)-len(valid),exact=sum(r["remaining_ms"]=="0" for r in valid),
                min_median_max_gain_ms=stats("gain_ms"),min_median_max_residual_ms=stats("remaining_ms"),
                min_median_max_tail_ms=stats("tail_ms"))

def https():
    rows=read("resultados",48)
    for r in rows:
        assert int(r["review_bytes"])<=2097152 and int(r["review_calls"])<=12
        if r["status"]=="CONFIRMED":
            assert r["target"]==r["expected"] and r["mode"] in {"cold","master","direct","publication"}
        else:
            assert not r["target"]
        if r["mode"]=="corrupt":
            assert r["status"]=="MISMATCH"
        if r["mode"] in {"multi","other-origin","query","loop","late","insufficient","mutable"}:
            assert r["loader_calls"]=="0"
    return dict(outcomes=Counter(r["status"] for r in rows),
                max_requests=max(int(r["review_calls"]) for r in rows),
                max_bytes=max(int(r["review_bytes"]) for r in rows))

def timing():
    rows=read("cadencia",512)
    assert len({(r["group"],r["trace_ms"],r["first_ms"],r["control"]) for r in rows})==512
    for r in rows:
        delay=int(r["first_ms"])
        ok=(r["control"] in ("clean","slide") and delay<850 and delay+int(r["trace_ms"])<2200)
        assert (r["admission"]=="CONFIRMED")==ok
        expected=12319000 if r["control"]=="slide" else 15322000
        assert int(r["position_us"])==(expected if ok else 9009000)
    return Counter(r["admission"] for r in rows)

if __name__=="__main__":
    print(json.dumps(dict(roundtrip=compare(),boundary=boundary(),timing=timing(),https=https()),indent=2))
