"""Compara árvores Git sem depender de nomes de branch móveis. Rodar da raiz com o SHA da C24."""
import csv
import subprocess
import sys
from pathlib import Path
here = Path(__file__).resolve().parent

def git(*args):
    return subprocess.check_output(['git', *args], text=True).strip()

refs = {'ancestral':'7f7af4cceba72ceab845a8243942e445cfa807c6',
        'beta4':'77cc0bb5f42f55c5e3877fc4d57a7df510c3f42b',
        'beta8':'e52632387e4f3895beaa46cecb34d7741fa301d8',
        'C21':'b45d8c4d21190266155b19e99940cd7caaaf7704',
        'C23':'2dd8dd5699ff5ed7f3dd9b85ef04e98368ecb0b2',
        'C24':git('rev-parse',sys.argv[1])}
assert git('merge-base',refs['C23'],refs['beta8'])==refs['ancestral']
def tree(ref):
    objects={}
    for line in git('ls-tree','-r',ref,'--','app/src/main','app/libs','app/build.gradle.kts','gradle/libs.versions.toml').splitlines():
        meta,name=line.split('\t',1)
        if any(p in name for p in ['/ui/screens/player/','/core/network/','/core/player/',
            '/ui/screens/stream/','/PlaybackUsage','/StreamRepository','/PlayerSettings','/MemoryBudget',
            '/LivePlayback','/PlaybackHttp','/StreamFallback','/Cloudflare']) or name.endswith(('.aar','.kts','.toml')):
            objects[name]=meta.split()[-1]
    return objects
trees={ref:tree(sha) for ref,sha in refs.items()}
paths=sorted(set().union(*trees.values()))
with (here/'objetos.csv').open('w') as f:
    w=csv.writer(f,lineterminator='\n')
    w.writerow(['caminho',*refs.keys()])
    for path in paths:
        w.writerow([path,*[t.get(path,'') for t in trees.values()]])
with (here/'arvores.csv').open('w') as f:
    w=csv.writer(f,lineterminator='\n')
    w.writerow(['versao','sha','grupo','igual_C23','alterado','so_C23','so_referencia'])
    for version,values in trees.items():
        for kind in ['player','aar','rede','fontes']:
            def match(path):
                return path.endswith('.aar') if kind=='aar' else {
                    'player':'/ui/screens/player/', 'rede':'/core/network/', 'fontes':'/ui/screens/stream/'}[kind] in path and path.endswith('.kt')
            before=trees['C23']
            names=[p for p in paths if match(p) and (p in before or p in values)]
            equal=sum(before.get(p)==values.get(p) for p in names)
            a=sum(p not in values for p in names)
            b=sum(p not in before for p in names)
            w.writerow([version,refs[version],kind,equal,len(names)-equal-a-b,a,b])
