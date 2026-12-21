from pathlib import Path
from xml.etree import ElementTree as ET
import sys,csv,hashlib,json,re,zipfile
base=Path(sys.argv[1])
data=base/'data'
def save(name,rows):
    with (data/name).open('w') as f:
        w=csv.DictWriter(f,list(rows[0]),lineterminator='\n')
        w.writeheader()
        w.writerows(rows)
def read(k):return (base/k).read_text().strip()
def parse(text):return dict(re.findall(r'(\w+)=([^ ]+)',text))
def archive(name):
    a=json.loads(read(name+'.json'))
    file=base/(name+'.zip')
    with file.open('rb') as f: assert 'sha256:'+hashlib.file_digest(f,'sha256').hexdigest()==a['digest']
    return zipfile.ZipFile(file)
def jvm():
    suites=[]
    c26=[]
    with archive('build-tcl-jvm-tests') as z:
        for mode in ['testFullDebugUnitTest','testFullReleaseUnitTest']:
            rows=[]
            for s in ET.fromstring(z.read(mode+'.xml')):
                assert not int(s.get('failures')) and not int(s.get('errors'))
                item=dict(tipo=mode,**{k:s.get(k) for k in ['name','tests','skipped','failures','errors','time']})
                if item['name'].endswith('C26ContinuityTest'):
                    for t in s.findall('testcase'):
                        assert not list(t)
                        c26.append(dict(tipo=mode,teste=t.get('name'),tempo_s=t.get('time')))
                rows.append(item)
            print(mode, [sum(int(r[k]) for r in rows) for k in ['tests','skipped','failures','errors']])
            suites.extend(rows)
    assert len(c26)==46
    save('jvm.csv',suites)
    save('testes-c26.csv',c26)
def upgrade():
    rows=[]
    for mode in ['ALLOW','BLOCK','ASK']:
        for enabled in ['true','false']:
            with archive('repair-tcl-upgrade-'+mode+'-'+enabled) as z:
                installed = None
                for phase in ['seed','update','reopen','restart']:
                    key='upgrade/'+enabled+'-'+phase+'/'
                    def text(k):return z.read(key+k+'.txt').decode().strip()
                    assert 'OK (1 test)' in text('instrument')
                    v=text('revision')
                    assert v==('15b5a2ed375a53c57e42431166d5c1747e0976ef' if phase=='seed' else read('repair-sha'))
                    obs=text('observations')
                    assert 'http='+mode+' isolated=3 dns='+enabled+' permissions=ok buffer=3 controls=3 journal=3' in obs
                    code=1110 if phase=='seed' else 1111
                    assert f'upgrade={phase} schema=2 code={code} persisted={enabled} actual={enabled} count=10 bytes=11000' in obs
                    msg=next(x.split('migration ')[1] for x in obs.splitlines() if 'migration profiles=' in x)
                    digest=dict(l.split() for l in text("installation").splitlines())["com.nuviodebug.com"]
                    assert re.fullmatch("[0-9a-f]{64}",digest)
                    if phase=="update": installed=digest
                    if phase in ("reopen","restart"): assert digest==installed
                    rows.append(dict(modo=mode,ativo=enabled,etapa=phase,code=code,revisao=v,sha256=digest,verificado=msg))
    save('atualizacao.csv',rows)
    print('fases',len(rows))
if 'jvm' in sys.argv:jvm()
if 'upgrade' in sys.argv:upgrade()
