#!/usr/bin/env bash
# bash comparar.sh CHECKOUT KIT NOVA_SAIDA 43|44
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
old="$here/../../../C43/validacao/local"
case "${4:-}" in
    43) export C44_EXPECT=false ;;
    44) export C44_EXPECT=true ;;
    *) exit 2 ;;
esac
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cp "$old"/{comparar.sh,Retorno.kt,Cadencia.kt} "$here/Fronteira.kt" "$work/"
mkdir "$3"
# Run the C43 harness unmodified. Its 43 flag selects all three fixtures.
bash "$work/comparar.sh" "$1" "$2" "$3" 43
for f in capturas43 voltas43 cadencia; do
    cmp "$old/$f.csv" "$3/$f.csv"
done
mv "$3/fronteira.csv" "$3/direita$4.csv"
