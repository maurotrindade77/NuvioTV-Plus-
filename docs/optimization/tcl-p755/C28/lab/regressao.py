"""Check the reference Gradle XML, run the same ten suites with only the laboratory variant first on the classpath."""
import csv,sys,subprocess,re
import xml.etree.ElementTree as ET
from pathlib import Path
work=Path(sys.argv[1]).resolve()
mode=sys.argv[2]
xml=Path("app/build/test-results/testFullDebugUnitTest")
rows=[]
suites=[]
for file in sorted(xml.glob("TEST-*.xml")):
    root=ET.parse(file).getroot()
    suites.append(root.attrib['name'])
    assert all(int(root.attrib[k])==0 for k in ('errors','failures','skipped'))
    for test in root.findall('testcase'):
        rows.append([test.attrib['classname'],test.attrib['name'],test.attrib['time']])
assert len(rows)==121 and len(suites)==10
with (work/'local.csv').open('w') as f:
    writer=csv.writer(f,lineterminator='\n')
    writer.writerow(['suite','teste','tempo_s'])
    writer.writerows(rows)
cp=(work/'testcp').read_text()
assert (work/mode/'compiled/com/nuvio/tv/ui/screens/player/HlsSegmentRepair.class').is_file()
p=subprocess.run(['java','-Xmx1500m','-cp','compiled:'+cp,'org.junit.runner.JUnitCore',*suites],cwd=work/mode,capture_output=True,text=True)
(work/mode/'regressao.log').write_text(p.stdout)
print(p.stdout[-350:])
if mode=="espera":
    assert p.returncode==1 and "Tests run: 121,  Failures: 1" in p.stdout and "persistentFailureEndsAndTheNextTaskCannotReplenishItsBudget" in p.stdout
else:
    assert p.returncode==0 and "OK (121 tests)" in p.stdout
