#!/usr/bin/env bash
# Lab only. Use a fresh work directory, the test classpath from cp.gradle and numbered synthetic media.
set -euo pipefail
lab=$(cd "$(dirname "$0")" && pwd)
out=$1
mkdir "$out"
cp "$2" "$out/testcp"
mkdir "$out/source"
cp "$lab"/{http.sh,restrita.diff,vigente.diff,Publicacao.kt} "$out/source/"
patch -d "$out/source" --fuzz=0 -p0 < "$lab/sinais.diff"
MODES="restrita vigente" bash "$out/source/http.sh" "$out" "$3"
python3 -B "$lab/sinais.py" "$out"
