#!/usr/bin/env bash
# Executor de análise em pasta temporária. Nenhum arquivo na árvore do projeto é escrito.
set -euo pipefail
d=$(cd "$(dirname "$0")" && pwd)
repo=$(realpath "$1")
kit=$(realpath "$2")
cd "$repo"
v=docs/optimization/tcl-p755
base=$v/C43/validacao/local
scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
cp "$base/Retorno.kt" "$d/Matriz.kt" "$scratch/"
sed '/^java -Xmx768m/,$d' "$base/comparar.sh" > "$scratch/run.sh"
cat >> "$scratch/run.sh" <<'INNER'
cp "$d/Matriz.kt" .
echo 'package com.nuvio.tv.domain.model' > Stream.kt
echo 'class Stream' >> Stream.kt
{
 echo 'package com.nuvio.tv.ui.screens.player'
 echo 'import android.os.SystemClock'
 sed -n '/^internal class CheckedOpening(/,/^}/p' "$repo/$p/CheckedOpening.kt"
} > Barrier.kt
java -Xmx768m -cp "$cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp "$cp" *.kt -d out
java -Xmx650m -cp "out:$cp" com.nuvio.tv.ui.screens.player.MatrizKt "$kit" "$out"
INNER
bash "$scratch/run.sh" "$repo" "$kit" "$d" 46
