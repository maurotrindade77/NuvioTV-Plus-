"""Conferir os APKs em uma cópia da árvore TV, com Python 3.11+ e SDK 35.0.0."""
import hashlib, json, os, re, subprocess, sys, zipfile
from pathlib import Path
if not __debug__:
    raise RuntimeError("Execute sem -O para manter as verificações")
dados = Path(__file__).resolve().parents[1] / "dados"
bt = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0"
old, new = map(Path, sys.argv[1:])
def inspect(path, name):
    receipt = json.loads((dados / name).read_text())
    with path.open("rb") as f:
        assert hashlib.file_digest(f, "sha256").hexdigest() == receipt["sha256"]
    assert path.stat().st_size == receipt["bytes"]
    badging = subprocess.check_output([bt / "aapt2", "dump", "badging", path], text=True)
    assert badging.startswith(receipt["package"])
    assert re.findall("^native-code: .*$", badging, re.M) == ["native-code: 'armeabi-v7a'"]
    assert "application-debuggable" not in badging
    assert "minSdkVersion:'24'" in badging and "targetSdkVersion:'36'" in badging
    signed = subprocess.check_output([bt / "apksigner", "verify", "--verbose", "--print-certs", path], text=True)
    assert "Number of signers: 1" in signed
    assert "Signer #1 certificate SHA-256 digest: " + receipt["certificate"] in signed
    for scheme in ("v2", "v3"):
        assert any(s.startswith("Verified using " + scheme + " scheme") and s.endswith(": true") for s in signed.splitlines())
    subprocess.run([bt / "zipalign", "-c", "-P", "16", "4", path], check=True)
    subprocess.run([sys.executable, "scripts/verify_tcl_arm32.py", path], check=True)
    with zipfile.ZipFile(path) as z:
        assert len(z.namelist()) == len(set(z.namelist()))
        vcs, = [k for k in z.namelist() if k.endswith("version-control-info.textproto")]
        assert 'revision: "' + receipt['revision'] + '"' in z.read(vcs).decode()
        libs = {k: hashlib.sha256(z.read(k)).hexdigest() for k in z.namelist() if k.startswith("lib/")}
        assert libs == receipt["native"]
    print(receipt["package"], receipt["sha256"])
    return receipt
a = inspect(old, "C24.json")
b = inspect(new, "C25.json")
assert a["native"] == b["native"] and a["certificate"] == b["certificate"]
assert len(a["native"]) == 28
print("Conferidos certificado e 28 arquivos nativos idênticos.")
