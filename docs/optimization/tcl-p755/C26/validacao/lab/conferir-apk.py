"""Verifica o APK da pré-release com Python 3.11+ e Android Build Tools 35+."""
from pathlib import Path
import argparse
import hashlib
import json
import re
import subprocess
import zipfile

def check(ok,what):
    if not ok: raise ValueError(what)

def inspect(apk,receipt,tools):
    check(apk.stat().st_size==receipt['bytes'],'Tamanho incorreto')
    with apk.open('rb') as stream:
        check(hashlib.file_digest(stream,'sha256').hexdigest()==receipt['sha256'],'Hash do arquivo incorreto')
    def run(command,*args):
        return subprocess.check_output([tools/command,*args,apk],text=True)
    info=run('aapt2','dump','badging')
    check(info.startswith(receipt['package']),'Pacote ou versão incorretos')
    check("application-debuggable" not in info,'APK de depuração')
    check([s for s in info.splitlines() if s.startswith('native-code:')]==["native-code: 'armeabi-v7a'"],'ABI incorreta')
    cert=run('apksigner','verify','--verbose','--print-certs')
    check("Number of signers: 1" in cert,'Quantidade de signatários')
    check('Signer #1 certificate SHA-256 digest: '+receipt['certificate'] in cert,'Certificado incorreto')
    for v in ['v2','v3']:
        check(re.search(r'^Verified using '+v+r' scheme.*: true$',cert,re.M),'Assinatura '+v)
    run('zipalign','-c','-P','16','4')
    with zipfile.ZipFile(apk) as z:
        check(len(z.namelist())==len(set(z.namelist())),'Entradas duplicadas')
        revision,=[k for k in z.namelist() if k.endswith('version-control-info.textproto')]
        check('revision: "'+receipt['revision']+'"' in z.read(revision).decode(),'Revisão incorreta')
        libs={k:hashlib.sha256(z.read(k)).hexdigest() for k in z.namelist() if k.endswith('.so')}
        check(libs==receipt['native'],'Biblioteca diferente da referência')
        for k in libs:
            with z.open(k) as f: header=f.read(20)
            check(header[:6]==b'\x7fELF\x01\x01' and header[18:20]==b'\x28\x00',k)
    print(apk.name,receipt['sha256'],len(libs),'bibliotecas ARM32. Assinatura e identidade conferidas.')

p=argparse.ArgumentParser()
p.add_argument('build_tools',type=Path)
p.add_argument('apk_c26',type=Path)
p.add_argument('--c25',type=Path)
args=p.parse_args()
data=Path(__file__).resolve().parents[1]/'data'
current=json.loads((data/'public-receipt.json').read_text())
old=json.loads((data/'control-receipt.json').read_text())
check(current['certificate']==old['certificate'] and current['native']==old['native'],'Base incompatível')
inspect(args.apk_c26,current,args.build_tools)
if args.c25: inspect(args.c25,old,args.build_tools)
