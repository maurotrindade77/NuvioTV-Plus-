"""Extrai as 12 janelas e pedidos da C33 das rodadas ACCA e CAAC originais."""
import csv, hashlib, sys, re
from pathlib import Path
from zipfile import ZipFile
d=Path(__file__).resolve().parent
root=Path(sys.argv[1])
sets=list(csv.DictReader(open(d.parents[1]/'C33/validacao/artefatos.tsv'),delimiter='\t'))
out=csv.writer(sys.stdout,lineterminator='\n')
out.writerow(['ordem','etapa','ensaio','primeiro','posicao','alvo','cortes','confirmada'])
n=success=0
for item in sorted(sets,key=lambda it:it['name']):
    if item['name'] not in ('tcl-repair-ACCA','tcl-repair-CAAC'):continue
    path=root/(item['artifact_id']+'.zip')
    assert hashlib.sha256(path.read_bytes()).hexdigest()==item['sha256']
    with ZipFile(path) as z:
        for f in sorted(z.namelist()):
            if not re.fullmatch('repair-C-p[0-3]/full/observations.txt',f):continue
            leg=int(f.split('/')[0][-1])
            assert z.read(f.split('/')[0]+'/revision.txt').decode().strip()=='924862259cbc9067171d8e2bfb4757ed54a09331'
            k=0
            for s in z.read(f).decode().split('sportCase=')[1:]:
                if s.split()[0]!='ab-delayed':continue
                pos,absolute,target=map(int,re.search(r'sportSwitch=.*?old=(\d+) absolute=(\d+) newOrigin=20 target=(\d+)',s).groups())
                t=int(re.search(r'sportManual=(\d+)',s)[1])
                segs=[c for tt,c in re.findall(r'sportGet=(\d+) clip=(\d+) step=1 ',s) if int(tt)>=t]
                assert segs and (absolute-pos)%3003==0 and absolute-20*3003==target
                hit='event=verified' in s
                out.writerow([item['name'][-4:],leg,k,(absolute-pos)//3003,pos,target,' '.join(segs),int(hit)])
                k+=1
                n+=1
                success+=hit
            assert k==3
assert n==12 and success==11
