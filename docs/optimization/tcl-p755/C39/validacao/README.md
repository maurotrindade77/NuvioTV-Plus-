# Validação da C39

## Conferência com os arquivos da branch

Na pasta deste documento, execute com Python 3.11 ou posterior e sem desativar as asserções.

```sh
python3 -B resumo.py | cmp - resumo.json
```

O cálculo usa os registros por troca e as diferenças pareadas. As pastas `primeira` e `segunda` são independentes. A primeira inclui os dados de reprodução anteriores à falha no temporizador. Apenas a segunda execução completou toda a matriz no mesmo fluxo. Os testes de interface em `results.json` vêm das duas execuções que acionaram os cartões com o controle remoto.

Para conferir a publicação, informe o diretório do Android Build Tools 35.0.0 e os APKs das duas versões. Inclua o APK sem assinatura quando disponível para verificar também o conteúdo comparado antes da assinatura.

```sh
python3 -B conferir.py "$BUILD_TOOLS" "$C38_APK" "$C39_APK" --receipt recibo.json
python3 -B conferir.py "$BUILD_TOOLS" "$C38_APK" "$C39_APK" --unsigned "$UNSIGNED_APK" --receipt recibo.json
```

## Regeneração a partir do GitHub Actions

[artefatos.json](artefatos.json) contém os identificadores dos arquivos e os resumos SHA-256 dos ZIPs. A disponibilidade depende da retenção do GitHub. Em `$LAB`, extraia os arquivos em subpastas com os nomes originais dos artefatos, mantendo os seguintes diretórios.

| Pasta sob `$LAB` | Origem |
| --- | --- |
| `migrations` | Execução 52027024756, pastas `tcl-repair-*` e `tcl-upgrade-*` |
| `segunda` | Execução 52030730675, pastas `tcl-repair-*`, `tcl-upgrade-*` e `tcl-android-fixtures` |
| `ui` | Execução 52029005140, pasta `tcl-android-fixtures` |
| `jvm` | Conteúdo de `tcl-jvm-tests` da execução 52027021967 |
| `jvm38` | Conteúdo de `tcl-jvm-tests` da execução 52010788604 |

Na pasta deste documento, os comandos a seguir gravam os resultados em uma pasta temporária. Na primeira série, o modo descritivo de `conferir-tv.py` conserva os campos de resolução ausentes. As verificações de contagem, instalação, revisão e formato conhecido continuam ativas. Os dois conjuntos de pares passaram no modo estrito de `pares.py`.

```bash
set -euo pipefail
out=$(mktemp -d)
python3 -B conferir-testes.py "$LAB" > "$out/results.json"
python3 -B cobertura.py "$LAB/jvm38" "$LAB/jvm" > "$out/cobertura.json"
python3 -B temporizador.py "$LAB/segunda" > "$out/temporizador.json"
for name in primeira segunda; do
    src="$LAB/segunda"
    revision=b27d18f646157665d4fd23ec7197a988c13797d9
    flags=()
    if [[ "$name" == primeira ]]; then
        src="$LAB/migrations"
        revision=bd609d8cc970304ce75b6251cec6d2c83e49e3d4
        flags=(--descrever)
    fi
    dest="$out/$name"
    mkdir "$dest"
    python3 -B reinicio.py "$src" "$revision" > "$dest/reinicio.json"
    python3 -B pares.py "$src" "$dest"
    python3 -B resumo-pares.py "$dest" > "$dest/pares.json"
    python3 -B cenas.py "$src" "$dest"
    python3 -B continuidade.py "$src" "$dest" > "$dest/continuidade.json"
    python3 -B conferir-tv.py "$src" "${flags[@]}" > "$dest/ab.csv"
    for script in qualidade recuperacao prolongado contraprova; do
        python3 -B "$script.py" "$src" > "$dest/$script.json"
    done
    for item in "$dest"/*; do
        cmp "$item" "$name/$(basename "$item")"
    done
done
cmp "$out/results.json" results.json
cmp "$out/cobertura.json" cobertura.json
cmp "$out/temporizador.json" segunda/temporizador.json
```

## Ensaios locais

Na raiz do repositório, use o artefato `timeline` da C38, ID 17936277699, extraído em `$TIMELINE`. O teste independente usa os AARs do projeto, baixa as dependências da JVM e substitui apenas o ambiente Android e o tipo de retorno da interface por definições mínimas. O player integrado foi exercitado separadamente no emulador.

```sh
bash docs/optimization/tcl-p755/C39/validacao/reproduzir-retornos.sh "$TIMELINE"
(cd scripts/c17 && python3 -B -m unittest test_restart)
```
