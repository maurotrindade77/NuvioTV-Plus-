"""Exige que todos os testes JVM aprovados na C33 também tenham passado na C34."""
from collections import Counter
import hashlib
import json
from pathlib import Path
import sys
from xml.etree import ElementTree as ET

def passed(path):
    cases = ET.parse(path).findall(".//testcase")
    if not cases or any(c.find("error") is not None or c.find("failure") is not None for c in cases):
        raise ValueError(path)
    names = Counter(c.get("classname")+"."+c.get("name") for c in cases if not len(c))
    return names, hashlib.sha256(path.read_bytes()).hexdigest()

out = {}
for kind in ("FullDebug","FullRelease"):
    (old,old_hash),(new,new_hash) = [passed(Path(directory)/("test"+kind+"UnitTest.xml"))
                                      for directory in sys.argv[1:]]
    if old-new:
        raise ValueError(sorted((old-new).keys()))
    out[kind]=dict(C33=old.total(),C34=new.total(),preserved=(old&new).total(),added=(new-old).total(),
                   previous_xml=old_hash,candidate_xml=new_hash)
print(json.dumps(out,indent=2))
