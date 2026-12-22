# Como reproduzir a auditoria da C33

A C32 de referência é a revisão `0299408e7`. A candidata é a revisão `924862259`. As duas ordens de instalação, as migrações e os testes de recuperação compartilham a mídia de uma única execução de laboratório.

## APK

Use Python 3.11 ou superior e Android Build Tools 35.0.0. Na raiz do repositório, defina `C32` e `C33` com os caminhos dos dois APKs assinados. A verificação exige o mesmo pacote e certificado, os dois esquemas de assinatura, as revisões gravadas nos APKs e igualdade das 28 bibliotecas nativas.

```bash
D=docs/optimization/tcl-p755/C33/validacao
tools="$ANDROID_HOME/build-tools/35.0.0"
python3 -B "$D/conferir.py" "$tools" "$C32" "$C33" --receipt "$D/recibo.json"
python3 -B scripts/verify_tcl_arm32.py "$C33"
python3 -B scripts/verify-tcl-introdb.py "$tools/dexdump" "$C33"
(cd "$D" && sha256sum -c SHA256SUMS.txt)
```

Para conferir também cada entrada do ZIP antes da assinatura, acrescente `--unsigned` e o caminho do APK sem assinatura à chamada de conferir.py.

## Consultas aos add-ons

Os testes C33 usam o cliente do aplicativo com servidores locais. Os nomes completos das verificações aprovadas constam em results.json. Para repeti-las em um ambiente Android já configurado, use o commit da candidata e a variante FullDebug.

```bash
./gradlew --max-workers=2 -PtclUnsignedRelease=true :app:testFullDebugUnitTest \
  --tests '*C33*' --tests '*SearchViewModel*' --tests '*MetaRepository*Test'
```

## Evidências de compilação e reprodução

Os ZIPs do Actions têm prazo de retenção. Confira os identificadores, tamanhos e hashes de artefatos.tsv. A execução 51172600887 contém os relatórios JVM e o APK sem assinatura. A execução 51172630976 contém os ensaios Android TV e as mídias.

Para o cálculo independente, guarde os ZIPs com o nome numérico do artefato seguido de .zip em uma pasta absoluta indicada por `z`. Para os demais verificadores, extraia cada ZIP no diretório absoluto `r` conservando o nome do artefato. Use `$r/jvm` para o conteúdo de tcl-jvm-tests, `$r/timeline` para a mídia numerada e `$r/migrations/<nome do artefato>` para os treze pacotes Android. Instale também FFmpeg, ffprobe e Pillow. O nome c32-intro.png dentro do ZIP identifica a rotina que gerou a captura desde a C32. A revisão em tree.txt identifica o código ensaiado.

```bash
D="$PWD/docs/optimization/tcl-p755/C33/validacao"
m="$r/migrations"
out=$(mktemp -d)
python3 -B "$D/conferir-testes.py" "$r" > "$out/results.json"
python3 -B "$D/interface.py" "$m" > "$out/interface.json"
python3 -B "$D/contraste.py" "$D/../../C32/capturas/c32-intro.png" "$m/tcl-android-fixtures/c32-intro.png" > "$out/contraste.json"
python3 -B "$D/conferir-tv.py" "$m" > "$out/ab.csv"
python3 -B "$D/recuperacao.py" "$m" > "$out/recuperacao.json"
python3 -B "$D/prolongado.py" "$m" > "$out/prolongado.json"
python3 -B "$D/qualidade.py" "$m" > "$out/qualidade.json"
python3 -B "$D/midia.py" "$r/timeline" > "$out/midia.json"
python3 -B "$D/verificar-amostras.py" "$m" "$r/timeline" > "$out/amostras.json"
python3 -B "$D/pares.py" "$m" "$out"
python3 -B "$D/resumo-pares.py" "$out" > "$out/pares.json"
python3 -B "$D/etapas.py" "$out/trocas.csv" > "$out/etapas.json"
(cd "$out" && python3 -B "$D/independente.py" "$z" "$D/artefatos.tsv")
cmp "$D/trocas.csv" "$out/trocas.csv"
cmp "$D/diferencas.csv" "$out/diferencas.csv"
cmp "$D/etapas.json" "$out/etapas.json"
```

A análise de etapas usa a mediana das diferenças de cada par. A diferença entre duas medianas pode dar outro número. Os casos de uma mesma instalação compartilham o dispositivo virtual e o relógio. As repetições informam a variabilidade local e não estabelecem uma margem estatística de equivalência entre aparelhos.

## Verificações complementares

O job `TCL lab repair-A-long` terminou os registros de reprodução da C32 e falhou na verificação posterior de foco. A expectativa herdada da C31 procurava o cartão de índice 69. Desde a C32 o painel inicia no primeiro. Preserve o ZIP dessa execução e extraia também o artefato `tcl-header-A` da execução 51181519107 em `$r/migrations/tcl-header-A` antes de executar `interface.py`. A contraprova usa a mesma C32. A mudança de teste é a revisão `21e2b4f71`. Nenhuma amostra de duração foi substituída.

Para verificar a presença de cada teste JVM anterior, extraia o ZIP tcl-jvm-tests da compilação da C32 em `$r32/jvm`. Rode o comando abaixo com as duas pastas que contêm os XMLs.

```bash
python3 -B "$D/cobertura.py" "$r32/jvm" "$r/jvm" > "$out/cobertura.json"
cmp "$D/cobertura.json" "$out/cobertura.json"
cmp "$D/independente.csv" "$out/independente.csv"
```

O controle específico do recuo em CAAC é uma experiência local adicional. Em uma cópia descartável da revisão compilada, copie `C33DelayedControlTest.kt` deste diretório para `app/src/test/java/com/nuvio/tv/ui/screens/player/` e rode `./gradlew --max-workers=2 -PtclUnsignedRelease=true :app:testFullDebugUnitTest --tests '*C33DelayedControlTest'`. A classe usa o cálculo real de transferência entre playlists e simula a ausência de uma referência temporal validada. O teste exige alvo de 108.015 ms, margem de 42.135 ms e diferença de 6.006 ms para a cena conhecida pelo gerador. Ele não está incluído nas contagens do Actions e não determina por que a referência faltou naquela execução.
