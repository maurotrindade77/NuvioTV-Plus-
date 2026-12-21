"""Gate for numbered synthetic media only. A GET or a clean player exit is insufficient."""
from pathlib import Path
from collections import defaultdict
import csv
import re
import sys


def rows(folder, name):
    with (folder / f"{name}.csv").open(encoding="utf-8") as f:
        yield from csv.DictReader(f)


def key(r):
    return r["ensaio"], r["caso"], r["rodada"]


def assess(events, reference, fatals):
    # Numbered HLS blocks contain five consecutive 3.003 s sections of 72 frames.
    lo, hi = int(reference["primeiro"]), int(reference["ultimo"])
    width = (hi - lo + 1) // 5
    if width != 72 or hi - lo + 1 != 5 * width:
        raise ValueError("This control expects 360 frames per block")
    pictures = [(int(e["visual"]), int(e["t"])) for e in events if "visual" in e]
    delivered = any(e.get("clip") == reference["bloco"] and e.get("fail") == "false"
                    and "sportGet" in e for e in events)
    before = next((i for i, (frame, _) in enumerate(pictures) if lo - 24 <= frame < lo), None)
    # Include at least the second after crossing. Y2 went backwards AFTER the last frame.
    after = next((i for i, (frame, _) in enumerate(pictures) if frame >= hi + 25), None)
    if before is None or after is None or before >= after:
        return "insufficient"
    span = pictures[before:after + 1]
    if any(tb < ta for (_, ta), (_, tb) in zip(span, span[1:])):
        return "clock"
    if any(b < a for (a, _), (b, _) in zip(span, span[1:])):
        return "regression"
    sections = {(frame - lo) // width for frame, _ in span if lo <= frame <= hi}
    if len(sections) != 5:
        return "missing"
    if not delivered:
        return "no_request_evidence"
    if fatals:
        return "restart"
    # This is a necessary condition only. Surface samples cannot certify audio or every frame.
    return "sampled"


def evaluate(base):
    events = defaultdict(list)
    for r in rows(base, "eventos"):
        events[key(r)].append(dict(re.findall(r"(\w+)=([^ ]+)", r["dado"])))
    references = {r["bloco"]: r for r in rows(base, "decodificacao")}
    results = {}
    for r in rows(base, "incidentes"):
        k = key(r)
        if k in results:
            raise ValueError("duplicate trial")
        results[k] = assess(events[k], references[r["bloco"]], int(r["fatais"]))
    return results


if __name__ == "__main__":
    if len(sys.argv) not in (1, 3):
        raise SystemExit("usage: continuidade.py [candidate_data expected_trials.csv]")
    result = evaluate(Path(__file__).resolve().parent.parent / "data")
    controls = {
        ("C27-I", "hole-flag", "1"): "missing",
        ("C27-I", "hole-flag-both", "1"): "missing",
        ("C27-O", "hole-flag", "1"): "sampled",
        ("RESTR-Y", "hole-next", "1"): "sampled",
        ("RESTR-Y", "hole-next", "2"): "regression",
        ("RESTR-Y", "hole-next", "3"): "insufficient",
    }
    for case, expected in controls.items():
        if result.get(case) != expected:
            raise SystemExit(f"{case}: expected {expected}, got {result.get(case)}")
    print("Historical controls verified", len(controls))
    if len(sys.argv) == 3:
        # Declare recoverable scenarios before running. Never drop missing trials or paused controls silently.
        current = evaluate(Path(sys.argv[1]))
        with open(sys.argv[2], encoding="utf-8") as f:
            expected = [key(row) for row in csv.DictReader(f)]
        if not expected or len(set(expected)) != len(expected):
            raise SystemExit("empty or duplicate candidate requirements")
        failures = {k: current.get(k, "not_run") for k in expected if current.get(k) != "sampled"}
        if failures:
            raise SystemExit(f"Continuity gate failed {failures}")
        print("Required visual samples verified", len(expected))
