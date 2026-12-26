"""Confere cada segmento observado entre a leitura de sportResult e a liberação do player."""
from hashlib import sha256
import json
from pathlib import Path
import sys
from qualidade import require, rows

root = Path(sys.argv[1])
checks = dict(C36=0, C37=0)
events = []
for order in ("ACCA", "CAAC"):
    folder = root / ("tcl-repair-" + order)
    for leg, tag in enumerate(order):
        version = {"A": "C36", "C": "C37"}[tag]
        log = folder / f"repair-{tag}-p{leg}" / "full/observations.txt"
        for i, block in enumerate(log.read_text().split("sportCase=")[1:]):
            checks[version] += 1
            summary, = rows(block, "sportResult")
            post, = rows(block, "sportPost")
            gets = rows(block, "sportGet")
            before = int(summary["requests"])
            require(before <= len(gets) == int(post["requests"]), "contagem final")
            if len(gets) == before:
                continue
            t = int(summary["t"])
            extra = gets[before:]
            release = next(int(s["sportSeek"]) for s in rows(block, "sportSeek")
                           if s["reason"] == "4" and int(s["sportSeek"]) >= t)
            # Record the single observed interval in the control, without excluding this pair.
            require((version, order, leg, i, summary["sportResult"]) ==
                    ("C36", "CAAC", 2, 2, "ab-shared"), "divergência adicional")
            require(len(extra) == 1 and t < int(extra[0]["sportGet"]) < release, "fora da janela")
            require(int(post["retries"]) == 0 and int(summary["fatals"]) == 0, "tentativas")
            events.append(dict(version=version, order=order, leg=leg, case=summary["sportResult"],
                result_ms=t, removal_ms=release, gets_at_result=before, gets_final=len(gets),
                extra=extra, tasks_after_removal=[x for x in rows(block, "sportTask")
                    if int(x["sportTask"]) >= release], log_sha256=sha256(log.read_bytes()).hexdigest()))
require(len(events) == 1 and checks == {"C36": 36, "C37": 36}, "cobertura")
print(json.dumps(dict(checked=checks, differences=events), indent=2))
