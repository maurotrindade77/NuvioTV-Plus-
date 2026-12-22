"""Confere as rotas sintéticas e os controles negativos, sem depender do APK ou de Secrets."""
from pathlib import Path
from csv import DictReader
import sys
from collections import Counter

def check(ok, msg):
    if not ok:
        raise ValueError(msg)

def read(root, name):
    with (root/(name+".csv")).open() as file:
        return list(DictReader(file))

def result(root, reader, name, case):
    row, = [r for r in read(root,name) if r["reader"]==reader and r["case"]==case]
    return row

def pair(old, new):
    for folder, version in [(old,"C30"),(new,"C31")]:
        current = version=="C31"
        def case(name, key):
            return result(folder, version, name, key)
        wire=read(folder,"live-wire")
        check(len(wire)==100, "HTTP")
        for key in ("redirect","page","missing","unavailable","privatepage"):
            entries=[r for r in wire if r["reader"]==version and r["case"]==key]
            ok=current and key in ("redirect","page")
            check([r["status"] for r in entries]==["200","200","200","307","200" if ok else "404"], key)
            check([r["server"] for r in entries]==["segments"]*4+["delivery"], key)
            check([r["credentials"] for r in entries]==["true"]*4+["false"],key)
            check(entries[-1]["site"]==str(current and key!="missing").lower(),key)
            check(entries[-1]["page"]==str(current and key not in ("missing","privatepage")).lower(),key)
            row=case("live-tls",key)
            check(row["intact"]==("3" if ok else "2") and row["status"]==entries[-1]["status"], key)
            official=result(folder,"stable","live-tls",key)
            check(official["intact"]==("2" if key in ("missing","unavailable") else "3"),key)
        for key in ("normal","single","limited","live"):
            row=case("vod",key)
            if current or key=="live":
                check((row["sequence"],row["status"],row["intact"])==("M|S0|S1|S2","200","3"),key)
            else:
                check(row["probes"]=="1" and row["status"]==dict(normal="200",single="404",limited="429")[key],key)
        for key in ("unicode","extra_unicode"):
            row=case("transport",key)
            check(row["status"]==("ok" if current else "IllegalArgumentException"),key)
        for key in ("mismatched","etag"):
            row=case("ranges",key)
            check(row["correct_body"]=="false" and row["statuses"]==
                  ("ok|MediaIntervalFailure" if current else "ok|ProtocolException"),key)
        for key in ("stable","expiring","same","full"):
            check(case("ranges",key)["correct_body"]=="true",key)
        check(case("routes","secure_origin")["body_ok"]==str(current).lower(),version)
        for key in ("secure_missing","origin","secure_sub"):
            check(case("routes",key)["status"]=="404",key)
        check(case("hls","origin")["status"]=="404","HTTP")
        check(case("transport","real404")["requests"]=="1","404")
        check(case("transport","persistent")["requests"]=="2","404")
        check(case("transport","after")["requests"]=="1","Retry-After")
    for f in old.glob('*.csv'):
        rows=f.read_text().replace("C30","C31").splitlines()
        after=(new/f.name).read_text().splitlines()
        check(len(rows)==len(after),f)
        check(Counter(r for r in rows if 'C31' not in r)==Counter(r for r in after if 'C31' not in r), f)
        if f.stem in ("windows","policy","hls","tls"):
            check(rows==after, f)
    print("Leitores de controle, credenciais, mídia e comandos de recuperação conferidos.")

if __name__=="__main__":
    pair(Path(sys.argv[1]),Path(sys.argv[2]))
