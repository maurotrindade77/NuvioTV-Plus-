"""Download ephemeral Actions artifacts for independent reproduction. Public numeric metadata only."""
import sys,subprocess,hashlib,json,zipfile
from pathlib import Path
out=Path(sys.argv[1])
out.mkdir(exist_ok=True,parents=True)
def api(item):
    return subprocess.check_output(['gh','api','repos/maurotrindade77/NuvioTV-Plus-/actions/'+item])
for run,title,letters,sha in [
    (50812833788,'study','DEFN','3cd63ce30feb376cf4c23b296e5cba9d3a9a159a'),
    (50813663494,'late','QS','3faa57d5e2156d631d8895aa32370465c094f513'),
    (50816576410,'routes','IOY','ff991c98b27d5b4a2adf55ef41aceecdde409a0c')]:
    meta=json.loads(api(f'runs/{run}'))
    assert meta['head_sha']==sha and meta['head_branch']=='nuviotv-tv-p755'
    (out/title).write_text(str(run))
    entries=json.loads(api(f'runs/{run}/artifacts?per_page=100'))['artifacts']
    for name in ['tcl-repair-'+i for i in letters]+(['timeline'] if title=='study' else []):
        item=max((a for a in entries if not a['expired'] and a['name']==name),key=lambda a:a['id'])
        data=api('artifacts/'+str(item['id'])+'/zip')
        assert 'sha256:'+hashlib.sha256(data).hexdigest()==item['digest']
        path=out/(title+'-'+name)
        path.with_suffix('.zip').write_bytes(data)
        path.with_suffix('.json').write_text(json.dumps({k:item[k] for k in ['id','name','digest']}))
        if name=='timeline':
            with zipfile.ZipFile(path.with_suffix('.zip')) as z:
                assert len(z.namelist())==len(set(z.namelist()))
                assert all((path/k).resolve().is_relative_to(path.resolve()) for k in z.namelist())
                z.extractall(path)
