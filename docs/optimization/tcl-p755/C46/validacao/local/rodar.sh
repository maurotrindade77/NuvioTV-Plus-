#!/usr/bin/env bash
set -euo pipefail
d=$(cd "$(dirname "$0")" && pwd)
repo=$(realpath "$1")
kit=$(realpath "$2")
mkdir -p "$3"
out=$(realpath "$3")
cd "$repo"
local45=docs/optimization/tcl-p755/C45/validacao/local
local43=docs/optimization/tcl-p755/C43/validacao/local
cp "$local45/entradas.csv" "$out/"
scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
cp "$local43/Retorno.kt" "$local45/Experimento.kt" "$d/Barreira.kt" "$scratch/"
sed '/^java -Xmx768m/,$d' "$local43/comparar.sh" > "$scratch/test.sh"
cat >> "$scratch/test.sh" <<'INNER'
cp "$d"/{Experimento,Barreira}.kt .
echo 'package com.nuvio.tv.domain.model' > Stream.kt
echo 'class Stream' >> Stream.kt
{
 echo 'package com.nuvio.tv.ui.screens.player'
 echo 'import android.os.SystemClock'
 sed -n '/^internal class CheckedOpening(/,/^}/p' "$repo/$p/CheckedOpening.kt"
} > Barrier.kt
java -Xmx768m -cp "$cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp "$cp" *.kt -d out
pkg=com.nuvio.tv.ui.screens.player
java -Xmx650m -cp "out:$cp" "$pkg.BarreiraKt" "$kit" > "$out/barreira.csv"
java -Xmx650m -cp "out:$cp" "$pkg.ExperimentoKt" "$kit" "$out" > "$out/bancada.csv"
INNER
bash "$scratch/test.sh" "$repo" "$kit" "$out" 46
for file in bancada reexecucao repeticao janelas transporte ancoras;do cmp "$out/$file.csv" "$local45/$file.csv"; done
