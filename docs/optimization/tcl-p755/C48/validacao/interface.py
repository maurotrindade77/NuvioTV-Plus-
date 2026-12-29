"""Confere as execuções da C47 por método e cenário e as sequências adicionais do seletor."""
from collections import Counter
import json,sys,struct
from pathlib import Path
from xml.etree import ElementTree as ET
old,lab=map(Path,sys.argv[1:])

def cases(root):
    out=Counter()
    for xml in root.rglob("TEST-*.xml"):
        items = list(ET.parse(xml).iter('testcase'))
        assert items and not any(c.find(t) is not None for c in items for t in ('failure','error','skipped')),xml
        out.update((xml.parent.name,c.get('classname'),c.get('name').replace('checkedChoiceRefreshesExpiredEvidenceOnceAndStaysOnFailure','explicitCheckStartsOnlyOnceAndExpiredEvidenceStaysOnSource')) for c in items)
    return out
a=cases(old)
b=cases(lab/"tcl-android-fixtures")
assert a.total()==105 and b.total()==106 and not a-b,a-b
panels=lab/"tcl-selector"
navigation=lab/"tcl-navigation"
for path in (panels,navigation):
    assert (path/"tree.txt").read_text()==(lab/"tcl-android-fixtures/tree.txt").read_text()
counts={}
for size in (720,1080):
    for style in ("standard","large","standard-rtl","large-rtl"):
        folder=panels/f"panel-selector-{size}-{style}"
        images=list(folder.glob("c21-*.png"))
        assert len(images)==21
        for image in images:
            data=image.read_bytes()
            assert len(data)>2000 and struct.unpack_from(">II",data,16)==(size*16//9,size)
        n=cases(folder)
        assert sum(m=="c21Remote" for _,_,m in n)==3
        counts[folder.name]={"png":len(images),"tests":n.total()}
for mode in "ACDB":
    folder=navigation/("navigation-"+mode)
    n=cases(folder)
    assert n.total()==2
    counts[folder.name]={"tests":n.total()}
print(json.dumps(dict(preserved=a.total(),candidate=b.total(),additional_methods=sorted(x[-1] for x in b-a),extra_runs=counts),indent=2))
