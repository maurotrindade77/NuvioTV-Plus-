# Como reproduzir a auditoria da C34

A C33 de referência é a revisão `924862259`. A candidata é a revisão `32223f1a7`. As duas ordens de instalação, as migrações e os testes de recuperação compartilham a mídia de uma única execução de laboratório.

## APK

Use Python 3.11 ou superior e Android Build Tools 35.0.0. Na raiz do repositório, defina `C33` e `C34` com os caminhos dos dois APKs assinados. A verificação exige o mesmo pacote e certificado, os dois esquemas de assinatura, as revisões gravadas nos APKs e igualdade das 28 bibliotecas nativas.

```bash
D=docs/optimization/tcl-p755/C34/validacao
tools="$ANDROID_HOME/build-tools/35.0.0"
python3 -B "$D/conferir.py" "$tools" "$C33" "$C34" --receipt "$D/recibo.json"
python3 -B scripts/verify_tcl_arm32.py "$C34"
python3 -B scripts/verify-tcl-introdb.py "$tools/dexdump" "$C34"
(cd "$D" && sha256sum -c SHA256SUMS.txt)
```

Para conferir também cada entrada do ZIP antes da assinatura, acrescente `--unsigned` e o caminho do APK sem assinatura à chamada de conferir.py.

## Evidências de compilação e reprodução

Os ZIPs do Actions têm prazo de retenção. Confira os identificadores, tamanhos e hashes de artefatos.tsv. A execução 51204046817 contém os relatórios JVM e o APK sem assinatura. A execução 51204075412 contém os ensaios Android TV e as mídias.

Para o cálculo independente, guarde os ZIPs com o nome numérico do artefato seguido de .zip em uma pasta absoluta indicada por `z`. Para os demais verificadores, extraia cada ZIP no diretório absoluto `r` conservando o nome do artefato. Use `$r/jvm` para o conteúdo de tcl-jvm-tests, `$r/timeline` para a mídia numerada e `$r/migrations/<nome do artefato>` para os quinze pacotes Android. Instale também FFmpeg, ffprobe e Pillow. O nome c32-intro.png dentro do ZIP identifica a rotina que gerou a captura desde a C32. O arquivo tree.txt identifica a árvore do laboratório. O arquivo revision.txt de cada instalação identifica a revisão testada.

```bash
D="$PWD/docs/optimization/tcl-p755/C34/validacao"
m="$r/migrations"
out=$(mktemp -d)
python3 -B "$D/conferir-testes.py" "$r" > "$out/results.json"
python3 -B "$D/interface.py" "$m" > "$out/interface.json"
python3 -B "$D/contraste.py" "$D/../../C33/capturas/c33-intro.png" "$m/tcl-android-fixtures/c32-intro.png" > "$out/contraste.json"
python3 -B "$D/conferir-tv.py" "$m" --descrever > "$out/ab.csv"
python3 -B "$D/recuperacao.py" "$m" > "$out/recuperacao.json"
python3 -B "$D/prolongado.py" "$m" > "$out/prolongado.json"
python3 -B "$D/qualidade.py" "$m" > "$out/qualidade.json"
python3 -B "$D/midia.py" "$r/timeline" > "$out/midia.json"
python3 -B "$D/verificar-amostras.py" "$m" "$r/timeline" > "$out/amostras.json"
python3 -B "$D/pares.py" "$m" "$out"
python3 -B "$D/continuidade.py" "$m" "$out" > "$out/continuidade.json"
python3 -B "$D/resumo-pares.py" "$out" > "$out/pares.json"
python3 -B "$D/etapas.py" "$out/trocas.csv" > "$out/etapas.json"
(cd "$out" && python3 -B "$D/independente.py" "$z" "$D/artefatos.tsv")
cmp "$D/trocas.csv" "$out/trocas.csv"
cmp "$D/diferencas.csv" "$out/diferencas.csv"
cmp "$D/etapas.json" "$out/etapas.json"
```

A análise de etapas usa a mediana das diferenças de cada par. A diferença entre duas medianas pode dar outro número. Os casos de uma mesma instalação compartilham o dispositivo virtual e o relógio. As repetições informam a variabilidade local e não estabelecem uma margem estatística de equivalência entre aparelhos.

O modo `--descrever` conserva a amostra sem resolução em `hole-fourth`. Sem ele, a verificação estrita de cobertura completa encerra com erro nessa amostra. A análise de `verificar-amostras.py` documenta a origem, os instantes adjacentes e outra lacuna no ensaio longo da C33. Nenhum valor anterior preenche as lacunas.

## Comparação com a C33

Os artefatos de controle constam no [inventário da C33](../../C33/validacao/artefatos.tsv). Extraia o conteúdo de `17599361246.zip` em `$r33/jvm`. Guarde também os ZIPs de ACCA e CAAC, de números 17599386467 e 17599674126, em `$z` com o mesmo padrão de nome numérico. Os dois últimos contêm os registros da investigação de 5,7 s, com onze confirmações da cena em doze trocas com atraso manual.

```bash
python3 -B "$D/cobertura.py" "$r33/jvm" "$r/jvm" > "$out/cobertura.json"
python3 -B "$D/extrair-c33.py" "$z" > "$out/janelas-c33.csv"
cmp "$D/cobertura.json" "$out/cobertura.json"
cmp "$D/janelas-c33.csv" "$out/janelas-c33.csv"
cmp "$D/independente.csv" "$out/independente.csv"
```

Para testar as duas ordens de entrega de eventos, use uma cópia descartável de cada revisão compilada. Mantenha `D` apontando para esta pasta de documentação por caminho absoluto. Use `edition=C33` na referência e `edition=C34` na candidata.

```bash
cp "$D/C34ReplayTest.kt" app/src/test/java/com/nuvio/tv/ui/screens/player/
MEDIA="$r/timeline" WINDOWS="$D/janelas-c33.csv" EDITION="$edition" \
  ./gradlew --max-workers=2 -PtclUnsignedRelease=true :app:testFullDebugUnitTest \
    --tests '*C34ReplayTest'
```

Compare as linhas `replay` da saída padrão do teste no relatório XML com [replay.json](replay.json). `original=-1` corresponde a um alvo não confirmado na ocorrência de referência. Este ensaio local invoca a lógica de cada revisão com player simulado e os bytes TS da linha do tempo. Não integra as contagens do Actions. Para repetir os testes JVM próprios da C34 na revisão da candidata, use `--tests '*C34PlaybackTest'` no mesmo comando.

## Leitura das medidas

Os dois emuladores usam ordens opostas de instalação. Cada ordem contém dois pares e três repetições por cenário. As 36 comparações pareadas reúnem atraso manual, mesma referência temporal e fontes sem vínculo. A posição e o marcador visual são as primeiras amostras após o avanço de vídeo e do relógio de áudio. As colunas de defasagem mostram quando cada amostra foi colhida. O vídeo pode ter avançado até a leitura. O sinal negativo indica conteúdo repetido. O ensaio adicional `ab-prior` tem uma observação por versão e fica fora das 36 comparações.

Os marcadores artificiais e os relógios são instrumentos de laboratório. A identificação desses marcadores não participa da política de troca do aplicativo. A simulação de disponibilidade no início de [recuperacao.json](recuperacao.json) exclui o tempo de rede e deve ser lida separadamente dos eventos medidos.
## Contraprovas e investigação da revisão inicial

O segundo teste de `C34ReplayTest.kt` usa os dois pontos de troca do ensaio `ab-delayed-pause` no primeiro laboratório, execução 51192771744. As linhas `pause` correspondem a [pausa.json](pausa.json). Com o segmento 56 inserido como controle, o teste exige as posições ideais. Com o 57 como primeiro depois da busca, exige a recusa de ambas as versões. O tempo da posição provém do registro `sportSwitch` de cada instalação e a numeração vem de `sportGet`.

Em `recuperacao.json`, `worst_completed_gap_ms` inclui apenas intervalos com retomada observada. Se o teste acabar antes da retomada após o último erro fatal, `unfinished_gap_lower_bound_ms` traz o mínimo observado até o fim. O caso original incompleto permanece no arquivo `inicial/recuperacao.json` de 51192771744. O ZIP 17604054135 da tentativa de inicialização que falhou antes da instalação não integra o inventário de medições. Aquela migração da revisão inicial usa o ZIP 17608141733 da repetição.

A execução final 51204075412 inclui as contraprovas na própria matriz de testes. Para a contraprova, extraia também os dois artefatos `tcl-repair-A-audit` e `tcl-repair-C-audit` em `$m`. Mantenha os ZIPs pelo identificador numérico em `$z`. A linha do tempo tem de coincidir com a usada no ensaio principal. Recalcule as 12 observações em separado.

```bash
python3 -B "$D/contraprova.py" "$m" > "$out/contraprova.json"
cmp "$D/contraprova.json" "$out/contraprova.json"
cmp "$D/continuidade.json" "$out/continuidade.json"
cmp "$D/recuperacao.json" "$out/recuperacao.json"
```

Para o ensaio inicial use também os dois pacotes de contraprova da sua própria execução. Para o ensaio final, os dois já fazem parte dos quinze pacotes da matriz. O arquivo `SHA256SUMS.txt` inclui as duas séries e a captura do botão.

## Revisão inicial descartada

A pasta [inicial](inicial) conserva a comparação que motivou a segunda compilação. O laboratório 51192771744 usou `7058ab745` e a contraprova 51200239779 usou `4ebacf31f`. Para conferir o mesmo código de produção nessas duas execuções, use `git diff --exit-code 7058ab745 4ebacf31f -- app/src/main app/build.gradle.kts gradle`. A compilação 51192740144 não foi assinada. Use os ZIPs de [inicial/artefatos.tsv](inicial/artefatos.tsv) em diretórios separados. O parâmetro `--initial` no final das chamadas a `conferir-tv.py`, `prolongado.py`, `pares.py`, `contraprova.py` e `independente.py` exige as revisões daquela rodada. As planilhas de recuperação, continuidade e etapas são calculadas sobre os dados de cada rodada. No modo inicial, use o inventário inicial ao chamar `independente.py`. Os scripts que conferem o APK e os relatórios de migração na raiz da pasta se aplicam à versão final.
