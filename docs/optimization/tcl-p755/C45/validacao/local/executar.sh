#!/usr/bin/env bash
# Uso: bash executar.sh REPOSITORIO KIT-C40 PASTA-DE-SAIDA
# JARS e MEDIA3_DECODER_AAR podem apontar para o cache local.
set -euo pipefail
d=$(cd "$(dirname "$0")" && pwd)
repo=$(realpath "$1")
kit=$(realpath "$2")
mkdir -p "$3"
out=$(realpath "$3")
cp "$d/entradas.csv" "$out/"
cd "$repo"
old=docs/optimization/tcl-p755/C43/validacao/local
original="$old/comparar.sh"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
# Reutiliza os stubs e a seleção de classes da bancada oficial. Sem Gradle/APK.
cp "$old"/{Retorno,Cadencia,Fronteira}.kt "$tmp/"
cp "$d"/Experimento.kt "$tmp/"
sed '/^java -Xmx384m/,$d; /^java -Xmx768m/i cp "$d/Experimento.kt" "$work/"' "$original" > "$tmp/rodar.sh"
cat >> "$tmp/rodar.sh" <<'RUN'
java -Xmx512m -cp "out:$cp" "$pkg.ExperimentoKt" "$kit" "$out" > "$out/bancada.csv"
RUN
bash "$tmp/rodar.sh" "$repo" "$kit" "$out" 45
