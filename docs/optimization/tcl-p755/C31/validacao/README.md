# Conferência da C31 · TCL P755

A versão de produção é a revisão `5f47775ae8820f883f46441ae9de8c21ee380075`. O controle C30 é `5580e290b41a2222047b56dd9cd063277508ed92`. Os CSV de rede são de servidores locais com conteúdo sintético. Nenhuma medição usa o serviço ou os dados de acesso do proprietário.

## Como conferir

No diretório desta documentação, com Python 3.11 ou posterior, execute os comandos aplicáveis.

```sh
sha256sum -c SHA256SUMS.txt
python3 verificar-rede.py rede/C30 rede/C31
python3 conferir.py "$ANDROID_HOME/build-tools/35.0.0" "$APK_C30" "$APK_C31" --receipt recibo.json
```

O verificador compara também o conteúdo com a compilação sem assinatura se receber `--unsigned "$APK_SEM_ASSINATURA"`. O recibo guarda as 28 bibliotecas e os hashes dos APKs. A verificação de uma cópia pública não requer o APK sem assinatura.

Para os artefatos com retenção temporária do Actions, extraia o conteúdo de `tcl-jvm-tests` em `$ARTEFATOS/jvm` e cada artefato `tcl-*` do laboratório em `$ARTEFATOS/migrations/<nome do artefato>`. As assinaturas digitais do APK e os hashes de ZIP dos artefatos têm finalidades diferentes.

```sh
python3 conferir-testes.py "$ARTEFATOS"
python3 conferir-tv.py "$ARTEFATOS/migrations" --descrever
python3 verificar-amostras.py "$ARTEFATOS/migrations" "$ARTEFATOS/timeline"
```

A primeira ferramenta confere XML, revisões, políticas, instalações e dados persistidos. A segunda exige a mesma mídia, as duas revisões, 18 cenários em cada, os pedidos contados pelo servidor e as amostras de resolução e velocidade. Em `ab.csv`, `fatals` conta eventos do player, que podem ser recuperados. `players` conta instâncias, inclusive trocas solicitadas. `first_fatal_to_pair_ms` mede do primeiro erro à primeira indicação posterior de áudio e imagem. `switch_delta_ms` compara o relógio sintético antes da troca à primeira amostra ativa disponível. O atraso da leitura aparece em `switch_sample_lag_ms`. Um valor em branco significa que aquela medida não se aplica. Uma execução por cenário e por revisão não define tendência de desempenho.

### Amostra sem formato e contraprova

O modo estrito de `conferir-tv.py`, sem `--descrever`, **reprova** a completude das dimensões em `persistent:production` na C31. O modo descritivo mantém o valor `nullxnull` em `ab.csv`. A resolução de saída nesse instante permanece desconhecida. O arquivo `amostras.json` discrimina todas as amostras. O procedimento extra verifica a integridade da linha do tempo, os quadros de entrada, o marcador registrado na superfície, o erro adjacente e a resolução antes e depois. A entrada é o artefato `timeline` da execução 51034343734. O laboratório de Android TV e a verificação local de completude são verificações distintas.

### Comparações na mesma máquina

Da execução 51041448047, extraia `tcl-repair-ACCA` e `tcl-repair-CAAC` no diretório `$ARTEFATOS/migrations` ao lado dos testes principais. Não substitua o controle original. Cada ordem usa uma TV emulada e alterna as instalações limpas de A (C30) e C (C31). Cada etapa executa três cenários três vezes. O tempo até progresso conjunto é medido a partir da solicitação de troca de fonte. Uma diferença positiva indica maior demora na C31.

```sh
python3 pares.py "$ARTEFATOS/migrations" .
python3 resumo-pares.py .
```

## Reprodução do laboratório local

Use JDK 17, Python, Node, OpenSSL, FFmpeg com libx264, DejaVu Sans Mono e o SDK do projeto. Aponte `OFICIAL` para uma cópia Git completa de NuvioMedia/NuvioTV e `FORK` para uma cópia descartável do Plus na revisão a medir. O extrator consulta os SHAs fixos sem trocar o checkout. A referência principal `stable` é o NuvioTV 1.1.1 em `4cb3e3492a1e17a911702e74926bedecd593edea`. O teste usa os leitores extraídos sob dependências comuns da JVM e uma implementação de teste de Uri. Não executa os APKs oficiais na TV.

Execute separadamente com `VERSAO=C30` e `VERSAO=C31` a partir deste diretório, usando uma pasta de saída nova. A configuração local de desenvolvimento e os caches Gradle devem estar disponíveis. O exemplo gera o classpath. No ensaio os JARs vieram das compilações FullDebug já disponíveis, com a infraestrutura de testes da C31.

```bash
set -euo pipefail
export C25_WORK="$(mktemp -d)"
export MEDIA="$C25_WORK/media"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/.gradle}"
cp -R bancada "$C25_WORK/ensaio"
bash "$FORK/scripts/c17/timeline.sh" "$MEDIA" 13
(cd "$FORK" && ./gradlew -I docs/optimization/tcl-p755/C25/lab/cp.gradle -PtclUnsignedRelease=true :app:testFullDebugUnitTest --tests '*PlaybackRedirectTest')
CP="$C25_WORK/testcp"
JAR="$FORK/app/build/intermediates/runtime_app_classes_jar/fullDebug/bundleFullDebugClassesToRuntimeJar/classes.jar"
cd "$C25_WORK/ensaio"
if [[ "$VERSAO" == C30 ]]; then sed -i 's/C31/C30/g' lab/Audit.kt; fi
python3 extract.py "$OFICIAL"
python3 fork.py "$FORK"
bash replay.sh "$CP" "$JAR"
if [[ "$VERSAO" == C31 ]]; then
    bash av.sh "$CP" "$JAR" "$C25_WORK/av"
    javac -cp "$JAR:$(cat "$CP")" Stress.java
    java -Xmx1g -cp ".:$JAR:$(cat "$CP")" Stress 100
fi
```

Compare as duas pastas `out` com `verificar-rede.py`. O replay gera um certificado local descartável. Ele nunca utiliza a chave de distribuição. Os 29 métodos incluem nove comparações e 20 testes do seletor de vídeo extraído do desenvolvimento oficial. Alguns erros e exceções Unicode são provocados no controle. A aprovação depende também dos CSV e dos controles negativos.

- `live-tls.csv` e `live-wire.csv` medem o redirecionamento do terceiro segmento com TLS. O campo `credentials` indica presença de pelo menos um dos três campos privados fictícios. Em `hls.csv` a troca direta usa HTTP entre portas distintas, sem essa autorização.
- `routes*`, `transport`, `tls` e `https` medem políticas de origem, codificação, status e negociação. `policy` isola a decisão inicial de repetição. `ranges` observa o leitor, antes da recuperação do controlador. `windows` isola o cálculo temporal.
- `vod.csv` diferencia manifesto M, sonda R e segmento S. Cada leitura bem-sucedida é comparada byte a byte. O servidor de uso único rejeita a segunda leitura do mesmo trecho.
- `segmentos.sha256` identifica a amostra inicial. A geração curta pode alterar bytes do contêiner. Nesta validação, a repetição com 13 s gerados localmente reproduziu os 12 CSV de cada revisão e os hashes decodificados de áudio e vídeo.
- Em `av.sh`, o multiplexador inicialmente reinseriu SPS/PPS. O controle de entrada detectou o problema antes de acionar o leitor. `strip.py` remove essas unidades somente na mídia de teste. `AV.kt` exige que elas estejam ausentes, verifica os pedidos, o tamanho e os bytes entregues. FFmpeg compara as saídas decodificadas com a segunda parte intacta. `av.txt` registra os resultados. O teste não valida o MediaCodec da TCL.

O teste de concorrência original falhou em FullRelease no primeiro build. Uma ordem controlada mostrou um bloco concluído ainda invisível à sessão e nenhuma liberação para uma alocação. Na mesma bateria local, houve 41 alocações e 40 liberações no teste de estresse com uma asserção em `okio.AsyncTimeout` durante a leitura. O novo teste força a conclusão antes do retorno do executor e verifica a devolução. Outro exige o cancelamento antes da chegada do corpo atrasado. Cem execuções aleatórias isoladas passaram tanto antes quanto depois. O ensaio determinístico é essencial para interpretar o resultado.
