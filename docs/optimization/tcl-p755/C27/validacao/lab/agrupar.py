"""Extract only numeric/synthetic playback events. Run after checking each artifact digest."""
from pathlib import Path
import csv,sys,hashlib,json,re,zipfile,subprocess
from collections import Counter
root=Path(sys.argv[1])
d=root/'data'
d.mkdir(exist_ok=True)
old='afc8795d194c8cdeaa3dc31ee0284237a2ab85f2'
rows=[]
archives=[]
for title,letters in [('pair','HKJL'),('repair','AC')]:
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
        control=group in 'HJA'
        version='C26' if control else 'C27'
        with zipfile.ZipFile(archive) as f:
            def read(name): return f.read(label+'/'+name)
            commit=read('revision.txt').decode().strip()
            assert commit==(old if control else (root/(title+'-sha')).read_text().strip())
            ledger=hashlib.sha256(read('timeline.sha256')).hexdigest()
            for phase in ['check','full']:
                text=read(phase+'/installation.txt').decode()
                assert 'OK (1 test)' in read(phase+'/instrument.txt').decode()
                assert 'code='+('1111' if control else '1112') in text and 'abi=x86_64 sdk=36' in text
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
            assert sum(rep.values())==dict(A=14,C=14,H=12,K=12,J=6,L=6)[group],rep
            archives.append(archiveRow)
assert len({r['midia'] for r in archives})==1
with (d/'android.csv').open('w') as f:
    o=csv.DictWriter(f,list(archives[0]),lineterminator='\n')
    o.writeheader()
    o.writerows(archives)
with (d/'eventos.csv').open('w') as f:
    o=csv.writer(f,lineterminator='\n')
    o.writerow(['ensaio','caso','rodada','politica','dado'])
    o.writerows(rows)
print(len(archives),'artefatos',len(rows),'eventos')
subprocess.run([sys.executable,Path(__file__).parent/'medir.py',d],check=True)
