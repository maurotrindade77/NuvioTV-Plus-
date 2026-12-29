# Validação da C46 para TCL P755

O [relatório da versão](../../RELATORIO-TCL-P755-C46.md) explica o escopo e as limitações. Os nomes A e C no laboratório indicam o controle C45 e a candidata C46. O número em nomes como C44VodSeekAndroidTest identifica a origem do teste. A revisão efetiva consta em testes.json e revisoes.py. Os hashes de artefatos identificam os arquivos ZIP temporários do GitHub. O recibo do APK usa o arquivo APK em si.

## Conferência independente

Use Python 3.11 ou posterior com asserções habilitadas, JDK 17 e Android Build Tools 35.0.0. Execute da raiz deste repositório.

```bash
set -euo pipefail
repo=maurotrindade77/NuvioTV-Plus-
v="$PWD/docs/optimization/tcl-p755/C46/validacao"
tmp=$(mktemp -d)
bt="$ANDROID_HOME/build-tools/35.0.0"
for i in 45 46; do
    curl -fLsS --retry 3 "https://github.com/$repo/releases/download/tcl-p755-candidato-$i/NuvioTV-Plus-TCL-P755-Candidato-$i.apk" -o "$tmp/c$i.apk"
done
python3 -B "$v/conferir.py" "$bt" "$tmp/c45.apk" "$tmp/c46.apk" --receipt "$v/recibo.json"
```

Com acesso aos artefatos do GitHub Actions dentro do prazo de retenção, continue na mesma sessão.

```bash
gh run download 52359584730 -R "$repo" -n tcl-jvm-tests -D "$tmp/jvm45"
gh run download 52361695814 -R "$repo" -n tcl-android-fixtures -D "$tmp/android45"
gh run download 52416293079 -R "$repo" -n tcl-jvm-tests -D "$tmp/jvm"
gh run download 52416293079 -R "$repo" -n tcl-full-release-unsigned -D "$tmp/unsigned"
gh run download 52416296400 -R "$repo" -p 'tcl-*' -D "$tmp/primeira"
python3 -B "$v/conferir.py" "$bt" "$tmp/c45.apk" "$tmp/c46.apk" --unsigned "$tmp/unsigned/tcl-full-release-unsigned.apk" --receipt "$v/recibo.json"
python3 -B "$v/cobertura.py" "$tmp/jvm45" "$tmp/jvm" > "$tmp/cobertura.json"
python3 -B "$v/conferir-testes.py" "$tmp" > "$tmp/testes.json"
python3 -B "$v/interface.py" "$tmp/android45" "$tmp/primeira" > "$tmp/interface.json"
python3 -B "$v/intervalos.py" "$tmp/primeira" > "$tmp/intervalos.json"
python3 -B "$v/temporizador.py" "$tmp/primeira" > "$tmp/temporizador.json"
python3 -B "$v/vod.py" "$tmp/primeira" > "$tmp/vod.csv"
python3 -B "$v/cenas.py" "$tmp/primeira" "$tmp"
cp "$v/tempos.py" "$tmp/"
python3 -B "$tmp/tempos.py" "$v/../../C45/validacao/cenas.csv" > "$tmp/tempos.json"
for f in interface.json cobertura.json intervalos.json temporizador.json cenas.csv retorno1.csv tempos.json vod.csv; do
    cmp "$v/$f" "$tmp/$f"
done
```

Os campos joint e visual_jump medem, em milissegundos, o tempo até a retomada conjunta e o desvio visual nessa retomada. A coluna first_surface_jump representa a primeira imagem observada na superfície. Uma imagem coberta pode não chegar ao espectador. O p90 usa o posto superior mais próximo. As séries ACCA e CAAC alternam a ordem e fornecem 12 pares por caso. A coluna firstScheduledVideoUs em vod.csv está em microssegundos. Os tempos do servidor local em manifestos.csv incluem fila e aquecimento da JVM. O valor −1 indica ausência de medição.

## Ensaios locais

O arquivo local/rodar.sh usa a bancada da C43, as entradas da C45 e a mídia sintética do kit da C40. Com o caminho do kit que contém Midia/00000.ts, execute `bash "$v/local/rodar.sh" "$PWD" "$kit" "$tmp/repetir"`. O script confere os hashes da mídia e reproduz os seis CSV de referência. O shell fornece um relógio de teste e classes mínimas para os tipos de interface. O teste Barreira.kt usa o período HLS da candidata e dois fluxos de amostras simulados. O resultado local/barreira.csv identifica se os fluxos estavam liberados. A coluna leituras conta chamadas repassadas a skipData, sem medir quadros físicos.

Os testes C46ManifestTest e C46GatewayTest estão nas suítes regulares. Para as medições adicionais, local/CandidateHttp.kt, Perm.kt e Transit.kt são bancadas JUnit avulsas. Use o classpath da variante FullDebugUnitTest com acesso às classes internas. Para as duas últimas, a propriedade JVM perms aponta para um arquivo com as 720 permutações de 140, 205, 270, 335, 400 e 465, uma por linha, separadas por espaços. As durações em permutacoes.json são virtuais e as contagens seguem a ordem mínimo, mediana, máximo. Os grupos seis, falha0 e unica representam sucesso, erro de transporte persistente no primeiro destino e 502 transitório. As linhas de C45 vieram da bancada de controle anterior. Em manifestos.csv, falha0 simula HTTP 502 persistente. O caso mistoFalha tem cinco manifestos legados e um ausente. Todos os testes de rede usaram endereços fictícios ou o servidor de loopback.

Os testes isolados do coordenador foram feitos antes do ajuste final da sessão de recuperação. Nenhum dos quatro arquivos desse ajuste participa da bancada de manifestos. As suítes integradas, as comparações de APK e a assinatura usam a revisão registrada no recibo.
