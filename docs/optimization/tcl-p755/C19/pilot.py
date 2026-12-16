"""Synthetic writer pilot on host SQLite. Run at the root of the C19 checkout."""
import csv
import re
import sqlite3
import sys
import tempfile
from pathlib import Path
from time import perf_counter_ns, process_time_ns

source = Path("app/src/main/java/com/nuvio/tv/data/local/PlaybackUsageDb.kt").read_text()
sql = [s or t for s,t in re.findall(r'execSQL\((?:"""(.*?)"""|"([^"]+)")',source,re.S)]
def query(prefix):
    statement, = [s for s in sql if s.startswith(prefix)]
    return statement

def pilot(seconds):
    with tempfile.TemporaryDirectory() as directory:
        path = Path(directory)/"usage.db"
        conn = sqlite3.connect(path)
        for statement in sql:
            if statement.startswith("CREATE TABLE"): conn.execute(statement)
        with conn:
            conn.execute(query("INSERT OR IGNORE INTO coverage"), ("A",0))
            conn.execute(query("INSERT OR IGNORE INTO active"), ("1",))
        cpu, clock = process_time_ns(), perf_counter_ns()
        count = 0
        for t in range(seconds,3601,seconds):
            count += 1
            volume = t*1000000
            with conn:
                conn.execute(query("INSERT OR REPLACE INTO ledger VALUES"), ("A","2026-12-15","1",volume,0,0))
                conn.execute(query("INSERT OR REPLACE INTO history"), ("1","A",0,"Film","Lab",0,volume,t*1000,1,0,1,"1"))
                conn.execute(query("DELETE FROM history"), ("A","A"))
                conn.execute(query("UPDATE active SET"), (count,"1"))
        elapsed, cpu = perf_counter_ns()-clock, process_time_ns()-cpu
        assert conn.execute("SELECT sum(media) FROM ledger").fetchone()[0] == 3600000000
        assert conn.execute("SELECT count(*) FROM history").fetchone()[0] == 1
        conn.close()
        return [seconds,count,elapsed,cpu,path.stat().st_size]

writer=csv.writer(sys.stdout,lineterminator="\n")
writer.writerow(["period_s","commits","elapsed_ns","cpu_ns","bytes"])
for interval in [30,60,60,30]*4:
    writer.writerow(pilot(interval))
