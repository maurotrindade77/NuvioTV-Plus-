"""Valida as oito execuções instrumentadas de intervalos e persistência, duas verificações cada."""
from hashlib import sha256
import json
from pathlib import Path
import sys
from xml.etree import ElementTree as ET

root = Path(sys.argv[1]) / 'tcl-range'
assert (root / 'tree.txt').read_text().strip() == '080b2e3cc82a98853fc87f01dcc3f0de7a684f5b'
assert (root / 'control-tree.txt').read_text().strip() == 'b5c91c7b5ada6c5aa36a836fab369d7f42c3cc41'
out = {}
for xml in sorted(root.glob('*/TEST-*.xml')):
    name = xml.parent.name
    assert name not in out
    suite = ET.parse(xml).getroot()
    cases = suite.findall('.//testcase')
    assert len(cases) == int(suite.get('tests')) == 2
    assert all(int(suite.get(k,0)) == 0 for k in ('errors','failures','skipped'))
    assert not any(child.tag in ('failure','error','skipped') for t in cases for child in t)
    expected = ({'crossingWhileLargeChunkStillArrives', 'seekAtEightyPercent'} if name.startswith('range-')
                else {'directRangeAndResume', 'transient502AndResume'})
    assert expected == {t.get('name') for t in cases}
    out[name] = dict(passed=2, methods=sorted(expected), xml_sha256=sha256(xml.read_bytes()).hexdigest())
assert set(out) == {f'range-{i}-{x}' for i,x in enumerate('ACCAAC',1)} | {'seek-c44-A','seek-c44-C'}
print(json.dumps(out,indent=2))
