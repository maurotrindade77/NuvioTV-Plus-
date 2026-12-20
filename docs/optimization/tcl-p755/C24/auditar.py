"""Conferir um download já existente, da raiz do repositório, sem instalá-lo."""
import argparse
from pathlib import Path
import hashlib
import json
import subprocess
import sys
import zipfile

def require(value, message):
    if not value:
        raise SystemExit(message)

def output(*args):
    return subprocess.check_output(args, text=True)

parser = argparse.ArgumentParser()
parser.add_argument("apk", type=Path)
parser.add_argument("build_tools", type=Path)
args = parser.parse_args()
root = Path(__file__).resolve().parent
receipt = json.loads((root / "recibo.json").read_text())
control = json.loads((root.parent / "C23/recibo.json").read_text())["signed"]
approved = receipt["signed"]
apk = args.apk.resolve()
bt = args.build_tools.resolve()
require(apk.stat().st_size == approved["bytes"], "Tamanho divergente")
with apk.open("rb") as source:
    digest = hashlib.file_digest(source, "sha256").hexdigest()
require(digest == approved["sha256"] == receipt["manifest"]["sha256"], "SHA-256 divergente")
cert = output(bt/"apksigner", "verify", "--verbose", "--print-certs", apk).splitlines()
require("Number of signers: 1" in cert, "Quantidade de assinantes divergente")
require(approved["certificate"] == control["certificate"], "Recibos incompatíveis")
require("Signer #1 certificate SHA-256 digest: "+control["certificate"] in cert, "Certificado divergente")
for scheme in ["v2", "v3"]:
    require(any(l.startswith("Verified using "+scheme+" scheme") and l.endswith(": true") for l in cert), scheme)
badging = output(bt/"aapt2", "dump", "badging", apk)
require(badging.startswith(approved["package"]), "Pacote ou versão divergente")
require([l for l in badging.splitlines() if l.startswith("native-code:")] == ["native-code: 'armeabi-v7a'"], "ABI")
require("application-debuggable" not in badging, "Depurável")
subprocess.run([bt/"zipalign", "-c", "-P", "16", "4", apk], check=True)
subprocess.run([sys.executable, "scripts/verify_tcl_arm32.py", apk], check=True)
with zipfile.ZipFile(apk) as package:
    paths = package.namelist()
    require(len(set(paths)) == len(paths), "Entrada duplicada")
    vcs, = [k for k in paths if k.endswith("version-control-info.textproto")]
    require('revision: "'+receipt["manifest"]["build_sha"]+'"' in package.read(vcs).decode(), "Revisão")
    libs = {k: hashlib.sha256(package.read(k)).hexdigest() for k in paths if k.startswith("lib/") or k.endswith(".so")}
    require(len(libs) == 28 and libs == approved["native"] == control["native"], "Bibliotecas divergentes")
print(approved["package"])
print(digest, apk.name)
print("Assinante, V2, V3, alinhamento, revisão e binários verificados.")
