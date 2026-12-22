"""Verificação independente do FullRelease C33 com Python 3.11+ e Android Build Tools 35.0.0."""
from pathlib import Path
import argparse,hashlib,json,re,subprocess
from zipfile import ZipFile

p=argparse.ArgumentParser()
p.add_argument("tools",type=Path)
p.add_argument("c32",type=Path)
p.add_argument("c33",type=Path)
p.add_argument("--unsigned",type=Path)
p.add_argument("--receipt",type=Path)
args=p.parse_args()

def check(cond, message):
    if not cond: raise ValueError(message)

def digest(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f,"sha256").hexdigest()

def inspect(apk, release, signed=True):
    def run(command,*opts):
        return subprocess.check_output([args.tools/command,*opts,apk],text=True)
    revision,code={32:("0299408e7e7e77baa2390956d175f7f72b5b45c4",1117),
                   33:("924862259cbc9067171d8e2bfb4757ed54a09331",1118)}[release]
    version=f"1.2.0-beta.4-tcl-c{release}"
    app="com.nuvioplus.tv.tclp755"
    badging=run("aapt2","dump","badging")
    check(badging.startswith(f"package: name='{app}' versionCode='{code}' versionName='{version}'"),"Pacote ou versão")
    check("application-debuggable" not in badging and "android.permission.REQUEST_INSTALL_PACKAGES" not in badging,"Depuração ou atualizador")
    check("minSdkVersion:'24'" in badging and "targetSdkVersion:'36'" in badging,"SDK")
    check([line for line in badging.splitlines() if line.startswith("native-code:")]==["native-code: 'armeabi-v7a'"],"ABI")
    cert="d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d"
    if signed:
        info=run("apksigner","verify","--verbose","--print-certs")
        check("Number of signers: 1" in info and "Signer #1 certificate SHA-256 digest: "+cert in info,"Certificado")
        for v in ("v2","v3"):
            check(re.search("^Verified using "+v+" scheme.*: true$",info,re.M),"Assinatura "+v)
        run("zipalign","-c","-P","16","4")
    with ZipFile(apk) as z:
        names=z.namelist()
        check(len(names)==len(set(names)),"Entrada duplicada")
        vcs,=[s for s in names if s.endswith("version-control-info.textproto")]
        check(f'revision: "{revision}"' in z.read(vcs).decode(),"Revisão do APK")
        hashes={}
        libs={}
        for name in names:
            if re.fullmatch(r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:RSA|DSA|EC|SF))",name,re.I): continue
            contents=z.read(name)
            hashes[name]=hashlib.sha256(contents).hexdigest()
            if name.startswith("lib/") or name.endswith(".so"):
                check(re.fullmatch(r"lib/armeabi-v7a/[^/]+\.so",name),"Biblioteca inesperada")
                check(contents[:6]==b'\x7fELF\x01\x01' and contents[18:20]==b'\x28\x00',"ELF")
                libs[name]=hashes[name]
        check(len(libs)==28,"Total de bibliotecas")
    return dict(package=app,versionCode=code,versionName=version,revision=revision,bytes=apk.stat().st_size,
                sha256=digest(apk),certificate=cert if signed else None,abi="armeabi-v7a",native=libs),hashes

baseline,_=inspect(args.c32,32)
check(baseline["sha256"]=="2bfb70b03354d3b5e664a1bbed65a0f76cab1e7321478a3a61df49350aa8f1b2","Controle C32")
current,payload=inspect(args.c33,33)
check(current["native"]==baseline["native"],"Diferença nativa para C32")
if args.unsigned:
    previous,entries=inspect(args.unsigned,33,False)
    check(payload==entries,"Alteração de conteúdo ao assinar")
    current["unsigned_sha256"]=previous["sha256"]
    current["compared_entries"]=len(payload)
if args.receipt:
    if args.receipt.is_file():
        expected=json.loads(args.receipt.read_text())
        check(all(expected.get(k)==v for k,v in current.items()),"Recibo")
    else:
        args.receipt.write_text(json.dumps(current,indent=2)+"\n")
print(current["versionName"],current["bytes"],current["sha256"],"ARM32, v2/v3, mesma assinatura e 28 bibliotecas da C32.")
