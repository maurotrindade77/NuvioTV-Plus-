"""Take stock C26 evidence and disposable synthetic Android TV artifacts. No URLs or pixel data."""
from pathlib import Path
import csv,json,re,sys,zipfile,hashlib
from collections import Counter
base=Path(sys.argv[1]) # docs/optimization/tcl-p755/C26/validacao/data
z=Path(sys.argv[2])
out=z/'dados'
out.mkdir(exist_ok=True)
table=[]
for trial,folder in [('C26-96','repair'),('C26-179','display')]:
    for row in csv.DictReader((base/folder/'eventos.csv').open()):
        if row['versao']=='C26' and row['caso'] in ['persistent','joint-healthy','joint-auto','joint-aligned','ab-delayed-trim','ab-shared','ab-delayed','ab-delayed-full','ab-delayed-late']:
            table.append([trial,row['caso'],1,row['dado']])
runs=[]
preliminary=[]
for kind,letters in [('c27study','GPV'),('c27cover','VW'),('c27gate','URT'),('c27start','URT')]:
    if not (z/kind).exists():continue
    sha=(z/(kind+'-sha')).read_text().strip()
    run=int((z/kind).read_text())
    for letter in letters:
        name='repair-'+letter
        data=z/(kind+'-tcl-'+name)
        if not data.with_suffix('.zip').exists():continue
        meta=json.loads(data.with_suffix('.json').read_text())
        # This Android emulator disconnected before U even started. The
        # rerun replaces its otherwise identically named archive.
        if meta['id']==17406870789:continue
        with data.with_suffix('.zip').open('rb') as f:
            assert meta['digest']=='sha256:'+hashlib.file_digest(f,'sha256').hexdigest()
        assert meta['name']=='tcl-'+name
        with zipfile.ZipFile(data.with_suffix('.zip')) as a:
            def read(key):return a.read(name+'/'+key).decode().strip()
            assert read('revision.txt')==sha
            for phase in ['check','full']:
                assert 'OK (1 test)' in read(phase+'/instrument.txt')
                install=read(phase+'/installation.txt').splitlines()[0]
                assert 'code=1111' in install and 'abi=x86_64' in install and 'sdk=36' in install
            timeline=hashlib.sha256(a.read(name+'/timeline.sha256')).hexdigest()
            assert timeline=='39c10e4017b6fabc386febb703b0d7f0ed3840a628af8f271c66e9db8b0765b1'
            observations=read('full/observations.txt')
            patch='cover.diff' in a.namelist()
            assert patch==(letter in ('W','T'))
            gate='start.diff' in a.namelist()
            assert gate==(letter in ('R','T'))
            runs.append(dict(estudo=kind,letra=letter,run=run,commit=sha,artefato=meta['id'],
                             hash_zip=meta['digest'],hash_lista=timeline,instalacao=install,cobertura=patch,controle_inicio=gate))
        rep=Counter()
        scope=None
        for line in observations.splitlines():
            item=re.search(r'\b(sport\w+|visual|layers|screenAt|holeAt|hintAt|gapAt|cover|partitionAt|confirmedAt|gateAt)=.*',line)
            if not item:continue
            msg=item[0].strip()
            if msg.startswith('sportCase='):
                scope=msg.split()[0].split('=')[1]
                rep[scope]+=1
            if scope and not msg.startswith('sportLookups='):
                assert '://' not in msg and 'token=' not in msg
                if kind=='c27gate':
                    if msg.startswith('sportResult='):
                        fields=dict(re.findall(r'(\w+)=([^ ]+)',msg))
                        assert (fields['terminal']=='true')==(letter!='U')
                        preliminary.append(dict(ensaio=kind+'-'+letter,caso=scope,rodada=rep[scope],
                              **{k:fields[k] for k in ('elapsed','attemptsChanged','terminal','crossedPicture','errors','fatals')}))
                else:
                    table.append([kind+'-'+letter,scope,rep[scope],msg])
        assert sum(rep.values())==dict(G=5,P=7,V=6,W=6,U=6,R=6,T=6)[letter]
if preliminary:
    with (out/'preliminar.csv').open('w') as f:
        w=csv.DictWriter(f,list(preliminary[0]),lineterminator='\n')
        w.writeheader()
        w.writerows(preliminary)
if runs:
    with (out/'android.csv').open('w') as f:
        w=csv.DictWriter(f,list(runs[0]),lineterminator='\n')
        w.writeheader()
        w.writerows(runs)
with (out/'eventos.csv').open('w') as f:
    w=csv.writer(f,lineterminator='\n')
    w.writerow(['ensaio','caso','rodada','dado'])
    w.writerows(table)
print(len(table),'events from C26 and',len(runs),'Android artifacts')
