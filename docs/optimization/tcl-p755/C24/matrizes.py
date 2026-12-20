from pathlib import Path
import sys,hashlib,csv,re,statistics as st,xml.etree.ElementTree as ET,json,subprocess,gzip
z=Path(sys.argv[1]) if len(sys.argv)>1 else Path(__file__).parent
d=Path('docs/optimization/tcl-p755/C24')
import io
def gzip_text(file):
 return io.TextIOWrapper(gzip.GzipFile(filename=d/file,mode='wb',mtime=0))
def table(path,rows):
 if not rows:return
 with (d/(path+'.csv')).open('w') as dest:
  w=csv.DictWriter(dest,list(dict.fromkeys(k for row in rows for k in row)),lineterminator='\n')
  w.writeheader();w.writerows(rows)
def cases(path):
 r=ET.parse(path).getroot()
 return list(r.findall('testsuite')) if r.tag=='testsuites' else [r]
def jvm():
 rows=[]; raw=[]
 for run in ['base','red','reading','vod','vod2','isolated','network2','terminal','full','complete','clean-suite','uncached','build']:
  if run=='build':dirs=[z/'build-tcl-jvm-tests']
  elif run=='base':dirs=sorted((z/'xml-base').glob('testFull*'))
  elif run in ('full','complete','clean-suite','uncached'):dirs=sorted((z/('xml-'+run)).glob('testFull*'))
  else: dirs=[z/('xml-'+run)]
  for folder in dirs:
   files=sorted(folder.glob('*.xml'))
   if not files:continue
   for group in ([[file] for file in files] if run=='build' else [files]):
    suites=sum([cases(f) for f in group],[])
    v=group[0].stem if run=='build' else (folder.name if folder.name.startswith('test') else 'C24 FullDebug')
    total={k:sum(int(s.get(k,0)) for s in suites) for k in ['tests','failures','errors','skipped']}
    rows.append(dict(etapa=run,escopo=v,classes=len(suites),**total))
    for s in suites:
     for case in s.findall('testcase'):
      status='falha' if case.find('failure') is not None or case.find('error') is not None else 'ignorado' if case.find('skipped') is not None else 'ok'
      raw.append([run,v,s.get('name'),case.get('name'),status,case.get('time')])
 table('jvm',rows)
 with gzip_text('jvm-casos.csv.gz') as fp:
  w=csv.writer(fp,lineterminator='\n');w.writerow(['etapa','escopo','classe','metodo','resultado','segundos']);w.writerows(raw)
def obs(line):
 return dict(re.findall(r'(\w+)=([^\s]+)',line))
def metrics():
 tests=[]; source=[]; live=[]; dns=[]; upgrades=[]; fixed=[]; trials=[]; details=[]; flows=[]; jobs=[]; long=[]; loss=[]; artifacts=[]
 for run in ['calibration','migration','supervision','preflight','initial','integrated','segment','sport','surface','patience','lag','clock','vodclock','joint','display','build-first','build','sign','publish']:
  if not (z/run).exists():continue
  id=(z/run).read_text().strip()
  jobfile=z/(run+'-jobs.json')
  if jobfile.exists():
   for r in json.loads(jobfile.read_text()):
    jobs.append(dict(etapa=run,run=id,**r))
  for f in sorted(z.glob(run+'-tcl-*.json')):
   m=json.loads(f.read_text());root=f.with_suffix('')
   artifacts.append(dict(etapa=run,run=id,id=m['id'],artefato=m['name'],bytes=m['size_in_bytes'],digest=m['digest']))
   if not root.is_dir():continue
   for xml in sorted(root.rglob('TEST-*.xml')):
    for s in cases(xml):
     for tc in s.iter('testcase'):
      tests.append(dict(etapa=run,artefato=m['name'],diretorio=xml.parent.relative_to(root),classe=tc.get('classname'),teste=tc.get('name'),segundos=tc.get('time'),resultado=','.join(c.tag for c in tc) or 'ok'))
   for log in sorted(root.rglob('observations.txt')):
    key=dict(etapa=run,artefato=m['name'],diretorio=log.parent.relative_to(root))
    setup={}; route={}; fail={}
    for line in log.read_text(errors='replace').splitlines():
     line=line.partition('): ')[2]
     if not line or len(line)>1800 or '://' in line:continue
     m0=obs(line)
     row={**key,**m0}
     if line.startswith('migration profiles='):setup=m0
     if run in ('preflight','integrated') and m['name'].startswith('tcl-upgrade-') and line.startswith('upgrade='):upgrades.append({**key,**setup,**m0})
     if line.startswith('trial=') and 'sha256' in m0:trials.append(row)
     if line.startswith('slow '):source.append(row)
     if line.startswith('resource=segment status='):fail=m0
     if line.startswith('segment404 '):live.append({**key,**fail,**m0})
     if line.startswith('fixed segment='):fixed.append(row)
     if line.startswith('grid=dns-'):route=m0
     if line.startswith('condition=dns-'):dns.append({**key,**route,**m0})
     if line.startswith('loss=') and 'first404' in m0:loss.append(row)
     if line.startswith('t=') and 'pssKiB' in m0 and 'mainMs' in m0:long.append(row)
     if line.startswith('passed='):flows.append(row)
     if re.match(r'^(?:clock|viewer=|lagSample=|patience |edge=|navigation |stats |episode-|mediaBytes=|heapAt=|command=|edgeCase=|binding|sport|visual=|parallelSeekMs=|rangeCase=|mode=|selector=|panelMs=|(?:movie|series) [a-zA-Z0-9_-]+ t=|resumeMs=|window=|partial |residual |slow |fixed |segment404 |resource=segment |condition=|grid=|migration |upgrade=|t=|task=|picture=|pictureBeyond=|result=|loss=|timer=|generation=|case=|passed=|requested=|memoryCase=|beyondMs=|edgeAt=|end elapsed=|elapsed=|trial=)',line):
      if not re.search('cookie|authorization|bearer |token|password|secret|\\burl=|signature|signed=|\\bhost=|headers=|@|\\bip=|/data/|/home/',line,re.I):details.append([*key.values(),line])
 for label,rows in [('jobs',jobs),('artefatos',artifacts),('android',tests),('instalacoes',trials),('lenta',source),('transitorio',live),('dns',dns),('migracao',upgrades),('segmento6',fixed),('hd',long),('perdas',loss),('duracao',flows)]:table(label,rows)
 with gzip_text('observacoes.csv.gz') as fp:
  w=csv.writer(fp,lineterminator='\n');w.writerow(['etapa','artefato','diretorio','observacao']);w.writerows(details)
 print('jobs',len(jobs),'artefatos',len(artifacts),'android',len(tests),'observacoes',len(details))
jvm()
metrics()
