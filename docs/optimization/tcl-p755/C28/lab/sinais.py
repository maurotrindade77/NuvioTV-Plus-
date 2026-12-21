"""Compare identical synthetic HTTP exchanges, without assuming that HTTP 200 proves identity."""
from pathlib import Path
import csv
import sys

out = Path(sys.argv[1])


def read(path):
    with path.open() as f:
        rows = list(csv.DictReader(f))
    data = {r["caso"]: r for r in rows}
    if len(rows) != len(data):
        raise ValueError("duplicate scenario")
    return data


def signature(row):
    return tuple(row[k] for k in ("pedidos", "http", "retry_after_s", "integro"))


old = read(Path(__file__).resolve().parent.parent / "data/http-restrita.csv")
y, z = (read(out / name / "http.csv") for name in ("restrita", "vigente"))
extras = {"duplicada", "duplicada_cancelar", "duplicada_tarde", "voltou", "vencida", "liberado", "ocupado"}
if set(y) != set(z) or set(z) != set(old) | extras:
    raise ValueError("incomplete HTTP matrix")
for name, row in old.items():
    if signature(row) != signature(y[name]) or signature(row) != signature(z[name]):
        raise ValueError(f"{name}: unexpected change")
for name in extras:
    no = ("3", "404", "", "false")
    busy = ("4", "503", "20", "false")
    control = busy if name == "ocupado" else no
    new = ("4", "200", "", "true") if name == "duplicada" else control
    if signature(y[name]) != control or signature(z[name]) != new:
        raise ValueError(f"{name}: {signature(y[name])} / {signature(z[name])}")
for row in (*y.values(), *z.values()):
    if int(row["reserva_final_ms"]) <= 0:
        raise ValueError("reserve exhausted")
print("HTTP observations", len(y) + len(z), "including mutated body negative controls")
