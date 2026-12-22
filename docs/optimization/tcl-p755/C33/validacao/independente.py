"""Independent reading of C32/C33 original zip files. Pass a folder containing the ZIPs named <artifact_id>.zip followed by artefatos.tsv as published at the C33 report."""
from pathlib import Path
import csv,hashlib,sys,re,io,zipfile,xml.etree.ElementTree as et
from collections import defaultdict,Counter
from statistics import median as med
root=Path(sys.argv[1])
tags={'A':'C32','C':'C33'}
activity=Counter()
cohorts=defaultdict(dict)
counts=Counter()
def take(row,key):
 return int(row[key])
for row in csv.DictReader(open(sys.argv[2]),delimiter='\t'):
 p=root/(row['artifact_id']+'.zip')
 assert p.stat().st_size==int(row['bytes']) and hashlib.sha256(p.read_bytes()).hexdigest()==row['sha256']
 counts['zips']+=1
 name=row['name']
 with zipfile.ZipFile(p) as data:
  for f in data.namelist():
   if f.endswith('.xml') and name in ['tcl-jvm-tests','tcl-android-fixtures']:
    xml=et.fromstring(data.read(f))
    tests=list(xml.iter('testcase'))
    assert tests and all(t.find('failure') is None and t.find('error') is None for t in tests)
    skip=sum(t.find('skipped') is not None for t in tests)
    label=f[:-4] if name=='tcl-jvm-tests' else 'AndroidTV'
    counts[label+'-passed']+=len(tests)-skip
    counts[label+'-skipped']+=skip
   if name.startswith('tcl-upgrade-') and f.endswith('/instrument.txt'):
    assert b'OK (1 test)' in data.read(f)
    counts['migrations']+=1
   if not (f.endswith('/full/observations.txt') and name.startswith('tcl-repair-')):continue
   code=tags[f.split('/')[0].split('-')[1]]
   folder=f.split('/')[0]
   assert data.read(folder+'/revision.txt').decode().strip()==dict(C32='0299408e7e7e77baa2390956d175f7f72b5b45c4',C33='924862259cbc9067171d8e2bfb4757ed54a09331')[code]
   trials=Counter()
   for block in data.read(f).decode().split('sportCase=')[1:]:
    case=block.split()[0]
    trials[case]+=1
    samples=[]
    for ln in block.splitlines():
     if 'sportTick=' not in ln or 'playing=true' not in ln:continue
     fields=dict(re.findall(r'(\w+)=(\S+)',ln))
     samples.append(fields)
     activity[(code,fields['resolution'],fields['renderer'],fields['speed'])]+=1
    if not name.endswith(('ACCA','CAAC')):continue
    order=name[-4:]
    stage=int(folder[-1])
    assert tags[order[stage]]==code
    instant=int(re.search(r'sportSwitch=(\d+)',block)[1])
    def first(tag):
     return next((int(t)-instant for t in re.findall(tag+r'=(\d+)',block) if int(t)>instant),None)
    both=first('sportBoth')
    tick=next(s for s in samples if take(s,'sportTick')>=instant+both)
    delta=take(tick,'seq')*take(tick,'step')*3003+take(tick,'pos')-int(re.search(r'sportSwitch=.*? absolute=(\d+)',block)[1])
    assert 'fatals=0 ' in block and 'terminal=false' in block
    value=[both,first('sportFrame'),first('sportClock'),first('sportPlayer'),max(int(s['drop']) for s in samples if s['id']==tick['id'] and take(s,'sportTick')>=instant+both),delta,block.count('sportGet=')]
    cohorts[(order,stage//2,case,trials[case])][code]=value
print(counts)
print(activity)
assert len(cohorts)==36 and all(len(pair)==2 for pair in cohorts.values())
def fmt(arr):
 m=med(arr)
 return (len(arr),min(arr),m,max(arr),med([abs(a-m) for a in arr]),sum(a>0 for a in arr))
labels=['conjunto_ms','quadro_ms','relogio_audio_ms','player_ms','pico_descartes','posicao_ms','segmentos']
with open('independente.csv','w') as out:
 w=csv.writer(out,lineterminator="\n")
 w.writerow(['ordem','par','cenario','repeticao','versao']+labels)
 for k,v in sorted(cohorts.items()):
  for code in ['C32','C33']:w.writerow([*k,code,*v[code]])
print('Métrica, medianas C32 e C33, diferenças (n, mín, mediana, máx, MAD, positivas)')
for i,label in enumerate(labels):
 pairs=[p for p in cohorts.values() if all(v[i] is not None for v in p.values())]; a,b=[[pair[code][i] for pair in pairs] for code in ('C32','C33')]
 print(label,med(a),med(b),fmt([y-x for x,y in zip(a,b)]))
for group in ('ACCA','CAAC','ab-delayed','joint-healthy','ab-shared','A-C','C-A'):
 q=[v for (order,idx,case,it),v in cohorts.items() if group in (order,case,'-'.join(order[2*idx:2*idx+2]))]
 print(group,fmt([v['C33'][0]-v['C32'][0] for v in q]),'pos med',med(v['C32'][5] for v in q),med(v['C33'][5] for v in q))
for name in ('C32','C33'):
 print(name,'repeticao',fmt([cohorts[(order,1,case,it)][name][0]-v[name][0] for (order,idx,case,it),v in cohorts.items() if idx==0]))
