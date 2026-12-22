# C30 · Como conferir a validação

As medições usam mídia sintética e testes instrumentados FullDebug no Android TV emulado. O arquivo distribuído é FullRelease minificado ARM32. Os resultados de desempenho são de laboratório. Os verificadores leem arquivos locais e não instalam o aplicativo. Use Python 3.11 ou posterior em uma cópia deste diretório. Direcione saídas para uma pasta de trabalho separada. Os resumos publicados não incluem logs pessoais, credenciais, mídia ou APKs.

## APK e proveniência

Baixe os APKs oficiais das pré-releases TCL [C29](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-29) e [C30](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-30). Para a comparação opcional de todas as entradas, extraia `tcl-full-release-unsigned` do build 50928745921. Com Android Build Tools 35.0.0, em Bash, defina os caminhos dos dois arquivos nas variáveis `APK29` e `APK30`.

```bash
python3 -B conferir.py "$ANDROID_HOME/build-tools/35.0.0" "$APK29" "$APK30" --receipt recibo.json
```

Acrescente `--unsigned CAMINHO_DO_APK_SEM_ASSINATURA` para validar também a igualdade das cargas antes e depois da assinatura. `recibo.json` preserva a revisão, as execuções, o hash de cada biblioteca nativa, a identidade pública e o SHA-256 do APK. A tag corresponde à revisão embutida. O commit posterior de laboratório mantém a árvore `app` de `5580e290b`.

## Dados do GitHub Actions

A disponibilidade dos arquivos brutos segue a retenção do GitHub. `lab-artifacts.tsv` e `extra-artifacts.tsv` identificam os arquivos com o respectivo SHA-256 do ZIP. Confira o hash antes de extrair. O resultado principal e o complementar contêm dois controles com o mesmo nome. Separe as pastas para preservar a falha original.

Defina `WORK` como caminho absoluto de um diretório vazio. Prepare as pastas a seguir.

- `$WORK/jvm` recebe os XML de `tcl-jvm-tests` do build 50928745921.
- `$WORK/migrations/NOME_DO_ARTEFATO` contém cada artefato `tcl-*` do laboratório principal 50928719654. `tcl-repair-A` dessa execução é o controle interrompido antes da injeção. `tcl-repair-C` é a série completa da C30. `tcl-repair-ACCA` fornece a primeira série de 36 trocas.
- `$WORK/combined` recebe `tcl-repair-C` do laboratório principal e `tcl-repair-A`, `tcl-repair-ACCA` e `tcl-repair-CAAC` do laboratório complementar 50935265348, preservando os nomes de pastas.
- O controle A é a revisão produzida para a C29 com as mesmas classes de teste da C30. C usa o código da C30. Os dois ensaios usam um comando de seek do controlador para representar o atraso deliberado. No complementar, a ordem ACCA significa C29, C30, C30, C29. CAAC inverte essa ordem em outro emulador. Cada instalação contém três repetições das mesmas três trocas. Os pares comparam instalações adjacentes e o mesmo índice de repetição.

```bash
mkdir -p "$WORK/primeira"
python3 -B conferir-testes.py "$WORK" > "$WORK/testes.json"
python3 -B conferir-tv.py "$WORK/combined" > "$WORK/ab.csv"
python3 -B pares.py "$WORK/migrations" "$WORK/primeira" primary
python3 -B resumo-pares.py "$WORK/primeira" > "$WORK/primeira/pares.json"
python3 -B encerramento.py "$WORK/primeira" > "$WORK/primeira/encerramento.json"
python3 -B pares.py "$WORK/combined" "$WORK" --describe
python3 -B resumo-pares.py "$WORK" > "$WORK/pares.json"
python3 -B encerramento.py "$WORK" > "$WORK/encerramento.json"
```

**Resultado negativo a reproduzir.** Execute também `python3 -B pares.py "$WORK/combined" "$WORK"` sem a opção descritiva. Esse comando exige contagem idêntica antes e depois do encerramento e termina com `ab-shared segments after snapshot`. Em modo descritivo, a diferença é impressa e preservada nas colunas `snapshot_gets` e `extra_gets`. O arquivo `encerramento.json` registra os dois casos, um em cada versão. A contagem final ainda precisa coincidir com os pedidos registrados pelo servidor. A linha inicial da bancada é escrita antes da chamada de saída. A notificação de remoção, motivo 4, também não mede o cancelamento no socket.

Em `ab.csv`, `players` conta instâncias observadas e `fatals` conta erros do player. Um erro pode ser recuperável pela aplicação. `first_fatal_to_pair_ms` mede do primeiro erro ao primeiro avanço conjunto posterior. `worst_gap_ms` mede a maior lacuna entre amostras de progresso conjunto. Pausas comandadas têm outra interpretação. `segment_gets` conta pedidos de segmentos da bancada, sem incluir manifestos e outras APIs. A contagem após o encerramento é verificada depois de 800 ms e da espera pelo servidor ocioso.

Em `trocas.csv`, cada duração parte da amostra que precede o comando. `joint_ms` exige avanço dos dois contadores na mesma leitura durante reprodução. Os campos `position_delta_ms` e `marker_delta_ms` usam o primeiro registro elegível da posição e da marca visual depois desse avanço. O atraso de cada amostra aparece nas colunas `*_lag_ms`. Um campo vazio indica observação indisponível. O ouvinte instalado pela bancada pode chegar depois da criação do decodificador. `drop_peak` é o maior valor observado do contador de descartes na tentativa ativa após a troca. Ele pode reiniciar e não equivale a FPS ou a uma soma de descartes entre sessões.

Em `diferencas.csv`, `delta` é C30 menos C29 em milissegundos. A mediana das diferenças pareadas pode ter sinal distinto da diferença entre medianas. As repetições no mesmo emulador não são amostras independentes de televisores. Não há teste de significância nem extrapolação para a TCL.

## Bancadas locais

`local.json` contém as contagens e os hashes dos XML das nove classes FullDebug. `regressao.txt` preserva o extrato das duas falhas esperadas contra a C29 e o resultado dirigido após a correção. Os testes da C30 estão no código da aplicação sob `app/src/test`.

Para conferir as tabelas já calculadas, basta executar os comandos seguintes.

```bash
python3 -B verificar-matriz.py matriz
python3 -B variacao.py matriz
python3 -B conferir-http.py http/C29.csv http/C30.csv
```

Para reconstruir os casos sintéticos, prepare dois diretórios de trabalho com o código das revisões de produção. Em cada um, usando a configuração de desenvolvimento do projeto e uma pasta temporária `C25_WORK` para o classpath, gere as classes com `./gradlew -I docs/optimization/tcl-p755/C25/lab/cp.gradle -PtclUnsignedRelease=true :app:testFullDebugUnitTest --tests '*PlaybackRedirectTest'`. Os JARs são os arquivos `app/build/intermediates/runtime_app_classes_jar/fullDebug/bundleFullDebugClassesToRuntimeJar/classes.jar` de cada compilação.

Em uma cópia do diretório `matriz`, extraia a sequência sintética usada pelo laboratório em `media` e confira `timeline.sha256`. Defina `J29` e `J30` com os caminhos absolutos dos JARs. Use o `testcp` da C30 em `CP`, mantendo o cache Gradle com o compilador Kotlin. Execute `bash run-matrix.sh C29 "$J29" "$CP"` e `bash run-matrix.sh C30 "$J30" "$CP"` nessa cópia. A bancada usa reflexão para construir a transferência e injeta a intenção. O player real não recebe as posições de referência. O teste de sensibilidade desloca apenas a origem editorial hipotética, sem alterar os destinos executados.

Para repetir a bancada HTTP, a partir de cada revisão, defina `HTTP_WORK` com um diretório contendo o `testcp` da respectiva compilação e `MEDIA_DIR` com o caminho da sequência. Execute `MODES=c27 bash docs/optimization/tcl-p755/C28/lab/http.sh "$HTTP_WORK" "$MEDIA_DIR"`. O nome histórico `c27` seleciona a implementação sem alterações da revisão em avaliação. A comparação usa o controle arquivado da auditoria da C29. Os tempos podem variar. A integridade negativa é esperada quando o servidor não entrega o segmento correto.
