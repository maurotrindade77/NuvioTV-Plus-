"""Read public TV test artifacts by run ID with gh, verify, and rerun the CSV analyses."""
from pathlib import Path
import hashlib, json, subprocess, sys
base=Path(sys.argv[1]).resolve()
base.mkdir(parents=True,exist_ok=True)
here=Path(__file__).resolve().parent
repo="repos/maurotrindade77/NuvioTV-Plus-"
def get(path):
    return json.loads(subprocess.check_output(['gh','api',repo+'/'+path]))
for label,job in json.loads((here.parent/'data'/'acoes.json').read_text()).items():
    if label not in ('build','repair','migration','display'): continue
    stage='repair' if label=='migration' else label
    root=base/label
    (root/'data').mkdir(exist_ok=True,parents=True)
    path='actions/runs/'+str(job['id'])
    run=get(path)
    if run['head_sha']!=job['sha'] or run['head_branch']!='nuviotv-tv-p755' or run['conclusion']!='success':
        raise RuntimeError(label)
    (root/(stage+'-sha')).write_text(job['sha'])
    live=get(path+'/artifacts?per_page=100')['artifacts']
    for meta in job['artefatos']:
        name=meta['name']
        if label=='build' and name!='tcl-jvm-tests':continue
        if label=='repair' and not name.startswith('tcl-repair-'):continue
        if label=='migration' and not name.startswith('tcl-upgrade-'):continue
        if label=='display' and not name.startswith('tcl-display-'):continue
        if Path(name).name!=name:raise ValueError(name)
        a,=[x for x in live if x['id']==meta['id'] and x['name']==name and not x['expired']]
        if a['digest']!=meta['digest']:raise ValueError('Digest alterado')
        part=root/(stage+'-'+name)
        part.with_suffix('.json').write_text(json.dumps(a))
        with part.with_suffix('.zip').open('wb') as stream:
            subprocess.run(['gh','api',repo+'/actions/artifacts/'+str(a['id'])+'/zip'],stdout=stream,check=True)
        with part.with_suffix('.zip').open('rb') as stream:
            if 'sha256:'+hashlib.file_digest(stream,'sha256').hexdigest()!=a['digest']:
                raise ValueError('Download incompleto')
    if label in ('repair','display'):
        for file in ['medir','resumo']:
            subprocess.run([sys.executable,here/(file+'.py'),root,stage],check=True)
        if label=='repair':
            subprocess.run([sys.executable,here/'relacionar.py',root/'data'/'repair'],check=True)
    else:
        subprocess.run([sys.executable,here/'extrair.py',root,'jvm' if label=='build' else 'upgrade'],check=True)
