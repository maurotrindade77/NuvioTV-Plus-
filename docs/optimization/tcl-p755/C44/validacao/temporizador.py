"""Conferência das três escalas do temporizador depois de restaurar a tela."""
from pathlib import Path
import json,sys

base=Path(sys.argv[1])/"tcl-repair-C-long"/"repair-C-long"
out={}
for scale in ("0","0.5","1"):
    folder=base/("timer-"+scale)
    status=json.loads((folder/"restart.json").read_text())
    assert status["passed"] and status["same_boot"] and status["exit_reason"]=="NONE" and not status["incidents"]
    assert "OK (1 test)" in (folder/"instrument.txt").read_text()
    out[scale]={k:status[k] for k in ['passed','exit_reason','same_boot','incidents']}
print(json.dumps(out, indent=2))
