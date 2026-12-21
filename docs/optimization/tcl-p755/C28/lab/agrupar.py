"""Extract only numeric/synthetic playback events. Run after checking each artifact digest."""
from pathlib import Path
import csv,sys,hashlib,json,re,zipfile,subprocess
from collections import Counter
root=Path(sys.argv[1])
d=root/'data'
d.mkdir(exist_ok=True)
expected={'study':'3cd63ce30feb376cf4c23b296e5cba9d3a9a159a','late':'3faa57d5e2156d631d8895aa32370465c094f513','routes':'ff991c98b27d5b4a2adf55ef41aceecdde409a0c'}
rows=[]
archives=[]
for title,letters in [('study','DEFN'),('late','QS'),('routes','IOY')]:
    for group in letters:
        label='repair-'+group
        prefix=root/(title+'-tcl-'+label)
        archive=prefix.with_suffix('.zip')
        if not archive.exists():
            if '--partial' in sys.argv: continue
            raise FileNotFoundError(archive)
        meta=json.loads(prefix.with_suffix('.json').read_text())
        with archive.open('rb') as file:
            assert 'sha256:'+hashlib.file_digest(file,'sha256').hexdigest()==meta['digest']
        version='OBS' if group=='S' else 'RESTR' if group=='Y' else 'C27'
        with zipfile.ZipFile(archive) as f:
            def read(name): return f.read(label+'/'+name)
            commit=read('revision.txt').decode().strip()
            assert commit==expected[title]
            if group=='S':assert any(k.endswith('espera.diff') for k in f.namelist())
            if group=='Y':assert any(k.endswith('restrita.diff') for k in f.namelist())
            ledger=hashlib.sha256(read('timeline.sha256')).hexdigest()
            for phase in ['check','full']:
                text=read(phase+'/installation.txt').decode()
                assert 'OK (1 test)' in read(phase+'/instrument.txt').decode()
                assert 'code='+'1112' in text and 'abi=x86_64 sdk=36' in text
                assert 'enabled=true persisted=true' in text
            archiveRow=dict(ensaio=version+'-'+group,execucao=(root/title).read_text().strip(),
                artefato=meta['id'],sha256=meta['digest'],revisao=commit,midia=ledger,apk=text.splitlines()[0])
            scope=None
            rep=Counter()
            policy=''
            for line in read('full/observations.txt').decode().splitlines():
                item=re.search(r'\b(sport\w+|visual|layers|screenAt|holeAt|hintAt|gapAt)=.*',line)
                if not item:continue
                msg=item[0].strip()
                if msg.startswith('sportCase='):
                    scope=msg.split()[0].split('=')[1]
                    policy=msg.split()[1].split('=')[1]
                    rep[scope]+=1
                if scope and not msg.startswith('sportLookups='):
                    assert '://' not in msg and 'token=' not in msg
                    rows.append([version+'-'+group,scope,rep[scope],policy,msg])
            assert sum(rep.values())==dict(D=8,E=8,F=4,N=4,Q=4,S=4,I=5,O=5,Y=4)[group],rep
            archives.append(archiveRow)
assert {r['midia'] for r in archives}=={'39c10e4017b6fabc386febb703b0d7f0ed3840a628af8f271c66e9db8b0765b1'}
with (d/'android.csv').open('w') as f:
    o=csv.DictWriter(f,list(archives[0]),lineterminator='\n')
    o.writeheader()
    o.writerows(archives)
with (d/'eventos.csv').open('w') as f:
    o=csv.writer(f,lineterminator='\n')
    o.writerow(['ensaio','caso','rodada','politica','dado'])
    o.writerows(rows)
print(len(archives),'artefatos',len(rows),'eventos')
subprocess.run([sys.executable,Path('docs/optimization/tcl-p755/C27/validacao/lab/medir.py'),d],check=True)
