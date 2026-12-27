#!/usr/bin/env bash
# Compara os resultados com os dados já publicados. Não modifica arquivos do repositório.
set -euo pipefail
v=$(cd "$(dirname "$0")" && pwd)
src=$(realpath "$1")
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cp "$v"/{cenas,tempos,revisoes}.py "$tmp/"
for name in primeira segunda auditoria; do
    python3 -B "$tmp/cenas.py" "$src/$name" "$tmp"
done
python3 -B "$tmp/tempos.py" "$v/../../C41/validacao/cenas.csv" > "$tmp/tempos.json"
python3 -B "$v/temporizador.py" "$src/primeira" > "$tmp/temporizador.json"
python3 -B "$v/conferir-testes.py" "$src" > "$tmp/testes.json"
python3 -B "$v/cobertura.py" "$src/jvm41" "$src/jvm" > "$tmp/cobertura.json"
for file in cenas.csv replica.csv retorno1.csv retorno2.csv tempos.json temporizador.json testes.json cobertura.json; do
    cmp "$tmp/$file" "$v/$file"
done
python3 -B "$v/local/conferir.py" | cmp - "$v/local/resumo.json"
echo "Conferidos os CSV, relatórios de tempo, testes, migrações e resumo HTTPS."
