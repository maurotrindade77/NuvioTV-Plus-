"""Recria somente as entradas auxiliares usadas por C40.kt com os dados históricos da C41."""
import csv
from pathlib import Path
import subprocess
import sys

kit = Path(sys.argv[1])
out = kit / "Laboratorio/dados"
out.mkdir(parents=True, exist_ok=True)
with (out / "pts.csv").open("w") as f:
    for k in range(120):
        source = kit / "Midia" / f"{k:05d}.ts"
        pts = subprocess.check_output([
            "ffprobe", "-v", "error", "-select_streams", "v:0", "-show_entries",
            "packet=pts", "-of", "csv=p=0", str(source)
        ], text=True).splitlines()[0].split(",")[0]
        print(k, int(pts), sep=",", file=f)
controls = Path("docs/optimization/tcl-p755/C41/validacao/local/dados/casos.csv")
modes = ("natural", "hint_only", "full", "wrong_pts", "changed", "truncated", "reordered",
         "missing", "stale", "cancel", "clock_conflict", "no_pts", "duplicate_unseen")
with controls.open() as f, (out / "ensaio.csv").open("w", newline="") as dst:
    w = csv.writer(dst, lineterminator="\n")
    w.writerow(["version", "route", "mode", "block", "first", "", "", "", "target"])
    total = 0
    for row in csv.DictReader(f):
        if row["id"].startswith("C40-"):
            continue
        version, route = row["id"].rsplit("-", 1)
        k, start, offset = (int(row[x]) for x in ("bloco","inicio","offset"))
        target = (k - start) * 3003 + offset
        assert target == int(row["esperado"])
        for mode in modes:
            w.writerow([version, route, mode, k, start + 17, "", "", "", target])
            total += 1
assert total == 260
