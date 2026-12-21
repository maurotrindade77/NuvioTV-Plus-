"""Verificação independente do FullRelease C29 com Python 3.11+ e Android Build Tools 35.0.0."""
from pathlib import Path
import argparse,hashlib,json,re,subprocess
from zipfile import ZipFile

p=argparse.ArgumentParser()
p.add_argument("tools",type=Path)
p.add_argument("c28",type=Path)
p.add_argument("c29",type=Path)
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
    revision,code={28:("d974cacde72e384437e1ef0e931bf76bc150441a",1113),
                   29:("c542a142f0452bb269e8dba6a07e9bc5408b68ba",1114)}[release]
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

baseline,_=inspect(args.c28,28)
check(baseline["sha256"]=="b359dc5e7e085881002ab89d9fa341e0b21980a4e53de4f96ee66913e6dc09b9","Controle C28")
current,payload=inspect(args.c29,29)
check(current["native"]==baseline["native"],"Diferença nativa para C28")
if args.unsigned:
    previous,entries=inspect(args.unsigned,29,False)
    check(payload==entries,"Alteração de conteúdo ao assinar")
    current["unsigned_sha256"]=previous["sha256"]
    current["compared_entries"]=len(payload)
if args.receipt:
    if args.receipt.is_file():
        expected=json.loads(args.receipt.read_text())
        check(all(expected.get(k)==v for k,v in current.items()),"Recibo")
    else:
        args.receipt.write_text(json.dumps(current,indent=2)+"\n")
print(current["versionName"],current["bytes"],current["sha256"],"ARM32, v2/v3, mesma assinatura e 28 bibliotecas da C28.")
