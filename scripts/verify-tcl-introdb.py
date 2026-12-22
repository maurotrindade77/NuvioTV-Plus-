"""Only the public, anonymous read endpoint is allowed. Never print APK strings."""
from collections import deque
from pathlib import Path
from subprocess import Popen, PIPE
from tempfile import TemporaryDirectory
from zipfile import ZipFile
import re
import sys

BASE = "https://api.introdb.app/"


def verify(tool, apk):
    api = "Lcom/nuvio/tv/data/remote/api/IntroDbApi;"
    signature = ".<init>:(" + api + "Lcom/nuvio/tv/data/remote/api/AniSkipApi;Lcom/nuvio/tv/data/remote/api/AnimeSkipApi;"
    previous = deque(maxlen=24)
    enabled = configured = False
    with TemporaryDirectory() as folder, ZipFile(apk) as z:
        dex = z.extract("classes.dex", folder)
        with Popen([tool, "-d", dex], stdout=PIPE, text=True, errors="replace") as proc:
            constructor = False
            for line in proc.stdout:
                if "const-class " in line and api in line:
                    urls = [s for s in previous if "const-string" in s and "https://" in s]
                    configured |= bool(urls and '"'+BASE+'"' in urls[-1])
                if "|[" in line:
                    constructor = signature in line
                if constructor and "Ljava/lang/CharSequence;.length:" in line:
                    enabled |= bool(previous and 'const-string' in previous[-1] and '"'+BASE+'"' in previous[-1])
                previous.append(line)
            if proc.wait() != 0:
                raise ValueError("DEX")
    return configured and enabled


if __name__ == "__main__":
    if sys.argv[1] == "prepare":
        path = Path(sys.argv[2])
        if re.search(r"^\s*INTRODB_API_URL\b", path.read_text(), flags=re.M):
            sys.exit("IntroDB: duplicate setting")
        with path.open("a") as output:
            output.write("\nINTRODB_API_URL="+BASE+"\n")
    else:
        if not verify(*sys.argv[1:]):
            sys.exit("IntroDB: absent or invalid")
        print("IntroDB: configured")
