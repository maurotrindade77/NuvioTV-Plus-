"""Download only the synthetic GitHub Actions artifacts used in this study."""
from pathlib import Path
import hashlib,json,subprocess,sys,zipfile,csv
repo='repos/maurotrindade77/NuvioTV-Plus-'
z=Path(sys.argv[1])
z.mkdir(exist_ok=True,parents=True)
here=Path(__file__).resolve().parents[1]
checks=list(csv.DictReader((here/'dados/android.csv').open()))
def get(path):
    return json.loads(subprocess.check_output(['gh','api',repo+'/'+path]))
for study in ['c27study','c27cover','c27gate','c27start']:
    rows=[r for r in checks if r['estudo']==study]
    run=rows[0]['run']
    rev=rows[0]['commit']
    root='actions/runs/'+run
    result=get(root)
    assert result['head_sha']==rev and result['head_branch']=='nuviotv-tv-p755'
    (z/study).write_text(run)
    (z/(study+'-sha')).write_text(rev)
    assets=get(root+'/artifacts?per_page=100')['artifacts']
    for letter in ['timeline']+[r['letra'] for r in rows]:
        label=letter if letter=='timeline' else 'tcl-repair-'+letter
        meta,=[a for a in assets if a['name']==label and not a['expired'] and a['id']!=17406870789]
        if label!='timeline':
            match,=[r for r in rows if r['letra']==letter]
            assert match['hash_zip']==meta['digest'] and int(match['artefato'])==meta['id']
        f=z/(study+'-'+label)
        (f.with_suffix('.json')).write_text(json.dumps(meta))
        archive=f.with_suffix('.zip')
        with archive.open('wb') as stream:
            subprocess.run(['gh','api',repo+'/actions/artifacts/'+str(meta['id'])+'/zip'],stdout=stream,check=True)
        with archive.open('rb') as stream:
            assert 'sha256:'+hashlib.file_digest(stream,'sha256').hexdigest()==meta['digest']
        if label=='timeline':
            f.mkdir(exist_ok=True)
            with zipfile.ZipFile(archive) as zip:
                assert all((f/name).resolve().is_relative_to(f.resolve()) for name in zip.namelist())
                zip.extractall(f)
        print(study,label,'OK')
