# Como conferir a C32

O [relatório](../../RELATORIO-TCL-P755-C32.md) contextualiza os dados. Os arquivos desta pasta são resultados e verificadores. O GitHub guarda os artefatos originais por tempo limitado. [artefatos.tsv](artefatos.tsv) identifica os ZIPs por execução, ID, nome, tamanho e SHA-256. Os PNGs publicados em [capturas](../capturas) são da interface sobre dados sintéticos.

## APK público

Use Python 3.11 ou superior e Android Build Tools 35.0.0. Na raiz do repositório, com os dois APKs de distribuição salvos localmente e as variáveis apontando para os arquivos, execute os comandos abaixo. O argumento opcional `--unsigned` permite comparar o conteúdo do APK da candidata com o original sem assinatura do build 51089240097.

```bash
D=docs/optimization/tcl-p755/C32/validacao
tools="$ANDROID_HOME/build-tools/35.0.0"
python3 -B "$D/conferir.py" "$tools" "$C31" "$C32" --receipt "$D/recibo.json"
python3 -B scripts/verify_tcl_arm32.py "$C32"
python3 -B scripts/verify-tcl-introdb.py "$tools/dexdump" "$C32"
(cd "$D" && sha256sum -c SHA256SUMS.txt)
```

## Material de laboratório

Extraia cada ZIP em uma pasta com seu nome de artefato. Use `$r/jvm` para o conteúdo de tcl-jvm-tests. Em `$r/migrations`, coloque os onze artefatos Android da execução 51125319484 e os dois tcl-repair-ACCA e tcl-repair-CAAC da 51140765627. Para o mesmo nome em uma reexecução, use o ZIP que corresponde ao ID em artefatos.tsv. Mantenha o tcl-repair-A adicional da 51140765627 em `$r/supplement`. Coloque a timeline da 51125319484 em `$r/timeline`. Para repetir a análise de mídia, instale FFmpeg e ffprobe. Use uma pasta vazia para as saídas recalculadas.

```bash
m="$r/migrations"
out=$(mktemp -d)
python3 -B "$D/conferir-testes.py" "$r" > "$out/results.json"
python3 -B "$D/interface.py" "$m" > "$out/interface.json"
python3 -B "$D/conferir-tv.py" "$m" > "$out/ab.csv"
python3 -B "$D/recuperacao.py" "$m" > "$out/recuperacao.json"
python3 -B "$D/prolongado.py" "$m" > "$out/prolongado.json"
python3 -B "$D/qualidade.py" "$m" > "$out/qualidade.json"
python3 -B "$D/midia.py" "$r/timeline" > "$out/midia.json"
python3 -B "$D/verificar-amostras.py" "$m" "$r/timeline" > "$out/amostras.json"
python3 -B "$D/pares.py" "$m" "$out"
python3 -B "$D/resumo-pares.py" "$out" > "$out/pares.json"
cmp "$D/trocas.csv" "$out/trocas.csv"
cmp "$D/diferencas.csv" "$out/diferencas.csv"
python3 -B "$D/controle.py" "$m" "$r/supplement" > "$out/controle.json"
```

O script controle.py usa os dois CSV conferidos e as duas leituras do controle. O script janela.py recebe, nessa ordem, as raízes dos dois controles que falharam na execução 51104791690 e a pasta de migrações final. A versão anterior do ZIP pode deixar de estar disponível após repetir o job. O resultado contém os hashes dos registros usados. O script repeticoes.py recebe as raízes dos ensaios preliminares 51067169788 e 51074646954. As séries preliminares não certificam o APK final. Para reproduzir o resultado de publicação, mantenha o modo estrito padrão dos verificadores.
