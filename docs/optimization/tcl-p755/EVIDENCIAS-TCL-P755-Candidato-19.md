# NuvioTV Plus · TCL P755 · Candidato 19

## Base e escopo

A branch `nuviotv-tv-p755` partiu de `b13e97ef628e7421edd4f8b0903328204533d57b`. O único commit posterior à [C18 compilada](https://github.com/maurotrindade77/NuvioTV-Plus-/tree/66be904d2888d582d42b81f40e8882ac7f6b1dd8) alterava a documentação. O [build da C18](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49166144754) terminou com sucesso nessa branch. A árvore independente do controle usa `66be904d2888d582d42b81f40e8882ac7f6b1dd8`. O download anônimo da [C18](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-18) resultou em SHA-256 `294f6e22f7505460e3481aaf262963823c175e29d3be285adf2ccdd91f03dcf4`, código 1103, `com.nuvioplus.tv.tclp755`, `armeabi-v7a`, certificado SHA-256 `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d`.

Ajustes → Reprodução → Consumo de dados mostra o volume observado de mídia por conta e perfil. A coleta começa ligada, com pausa persistente para a TV. A seção das dez últimas visitas abre o detalhe pelo botão OK. O gráfico permite selecionar cada mês. Os períodos se sobrepõem. A semana começa na segunda-feira local e a janela de doze meses inclui o mês vigente. Os números usam MB e GB decimais. A remoção de títulos conserva o acumulado. A limpeza do perfil remove também os totais desse perfil.

## Contrato e cobertura

| Rota | Como interpretar |
|---|---|
| HLS, DASH e progressivo no Media3 | Um TransferListener por fábrica HTTP concreta contabiliza incrementos recebidos, inclusive leituras descartadas para alcançar uma posição. O total exclui cabeçalhos, overhead de transporte, buffers ainda sem entrega à fonte e corpos de erro que a fonte não lê. O contador continua ativo com os diagnósticos fechados. |
| Intervalos paralelos | A fábrica subordinada de OkHttp recebe o observador. Isso inclui sondas, leituras convencionais, diretas e antecipadas feitas por essa fábrica. A contagem é associada à visita que iniciou a fonte. |
| Cache | A fonte de rede fica antes do cache. As releituras locais passam fora do contador. Uma nova transferência real do mesmo trecho conta novamente. |
| Legendas | As trilhas baixadas pela própria fonte de mídia entram na contagem. O downloader associado à fonte contabiliza a legenda externa ao obter o corpo completo. A leitura posterior do vetor em memória acrescenta zero. Transferências incompletas desse downloader podem ficar de fora. |
| DNS, capas e catálogos | Excluídos dos totais de títulos. A classificação usa o host disponível localmente. Um domínio que encaminhe para rede privada ou proxy pode ocultar sua origem. |
| TorBox direto | Segue a medição HTTP(S) quando a reprodução usa a fonte Media3 elegível. |
| Torrent local, Usenet local | A conexão do motor com o player é local. Os agregados do motor podem envolver outras tarefas e não permitem atribuição segura a um episódio. |
| MPV, RTSP e player externo | Cobertura indisponível para os bytes dessas rotas. Uma troca de motor pode deixar volume conhecido com cobertura parcial. |
| Aplicativo nesta TV | O perfil principal pode ver o último intervalo contínuo observado de RX e TX do próprio UID durante o uso do player, enquanto o processo existe. Pode incluir capas, mídia, outros perfis e rede local. Quedas, mudança de inicialização e amostras indisponíveis reiniciam a base. Usar o volume como referência local, sem somá-lo aos títulos ou estimar faturamento. |

Os totais diários usam bytes de 64 bits. Cada visita tem identificador independente e instantâneos cumulativos. O gravador substitui o instantâneo de cada dia dentro da transação e consolida a visita encerrada em acumulados diários. O histórico guarda os dez inícios confirmados mais recentes. Uma nova tentativa pode acrescentar bytes a uma visita existente. Uma abertura sem reprodução fica separada. Quando o processo é interrompido, a reabertura consolida o último lote recuperável como parcial.

## Piloto local de gravação

O [piloto](C19/pilot.py) executa as instruções SQL do aplicativo em SQLite do host. Simula uma hora a 1 MB/s, oito rodadas por intervalo em ordem alternada. Medianas para 30 s e 60 s, respectivamente, de 233,7 e 119,7 ms de tempo total de execução, 65,3 e 33,0 ms de CPU, 40.960 bytes de banco nos dois casos. Cada rodada confirmou 3.600.000.000 bytes e um detalhe. Escolha de 30 s para limitar a perda potencial entre gravações periódicas, além das transições. Atrasos no agendamento e falhas de gravação podem aumentar essa janela. O custo na TV depende do armazenamento do aparelho. [Resultados brutos](C19/pilot.csv)

## Reprodução dos ensaios

O projeto usa JDK 17, Gradle 8.13, SDK 36 e Build Tools 35.0.0. Os testes locais usam uma árvore da candidata com os AARs de mídia da C18. Os emuladores Android TV API 36 x86_64 usam os arquivos sintéticos gerados em `scripts/c17` e a versão instrumentada FullDebug. Os jobs de uma hora e de estresse usam máquinas separadas. As aberturas e os pares usam a mesma máquina em cada matriz de comparação. As diferenças entre máquinas limitam inferências de desempenho.

```sh
python3 native/usenet/scripts/fetch_prebuilts.py
python3 docs/optimization/tcl-p755/C19/pilot.py
./gradlew -Pdebuggable=true -PtclUnsignedRelease=true :app:compileFullDebugAndroidTestKotlin :app:testFullDebugUnitTest --tests '*C19Playback*'
gh workflow run pr-full-debug-build.yml --ref nuviotv-tv-p755 -f tcl_android_fixtures_only=true
gh workflow run pr-full-debug-build.yml --ref nuviotv-tv-p755 -f tcl_unsigned_release=true
```

A compilação local inicial encontrou um runtime Java sem compilador e, com JDK 17, uma inferência de tipos incompatível nas matrizes de parâmetros SQL. A correção está em `f9351f174`. Na primeira execução do [laboratório Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49619305423), os jobs de aberturas e estresse com coleta ligada receberam HTTP 429 do Maven Central ao resolver Gson 2.10.1 antes dos testes.

## C19 · validação da contagem

A revisão [5aeb47212583ff34ff3c270eb42a4022848d48a9](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/5aeb47212583ff34ff3c270eb42a4022848d48a9) separa dois cenários distintos de pausa, exige saída de vídeo ou progresso de áudio para confirmar a reprodução e inclui o corpo das legendas externas obtidas pelo downloader associado à fonte. As verificações locais usam os [resultados JVM](C19/local-debug.xml). No [Android TV](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49663996566) o XML de cada método é a evidência da igualdade verificada por asserção. Casos 1–8 usam corpos reais servidos em loopback de teste. As fábricas de teste podem admitir loopback. O teste com o filtro de produção confirma a exclusão do host local. Casos de persistência usam SQLite Android com relógio e valores controlados. [XML Android](C19/android.xml)

| Caso | Esperado | Medido | Método | Resultado |
|---:|---|---|---|---|
| 1 | 903.000 B | 903.000 B | cases1to3PlaylistAndGrid | Passou |
| 2 | 1.323.000 B | 1.323.000 B | cases1to3PlaylistAndGrid | Passou |
| 3 | 420.000 B excluídos | 420.000 B excluídos | cases1to3PlaylistAndGrid | Passou |
| 4 | 1.000.000 B | 1.000.000 B | cases4to8RangesCacheAndCancellation | Passou |
| 5 | 125.000 locais, 0 de rede | 125.000 locais, 0 de rede | cases4to8RangesCacheAndCancellation | Passou |
| 6 | 1.000.000 B | 1.000.000 B | cases4to8RangesCacheAndCancellation | Passou |
| 7 | 1.125.000 B | 1.125.000 B | cases4to8RangesCacheAndCancellation | Passou |
| 8 | 1.125.000 B | 1.125.000 B | cases4to8RangesCacheAndCancellation | Passou |
| 9 | 10 até 1 | 10 até 1 | cases9to16and20AtomicHistory | Passou |
| 10 | 11.000.000.000 B | 11.000.000.000 B | cases9to16and20AtomicHistory | Passou |
| 11 | B com 200 B e A com 11 GB | B com 200 B e A com 11 GB | cases9to16and20AtomicHistory | Passou |
| 12 | 1 item, 600 B | 1 item, 600 B | case12RetriesAndPause e cases9to16and20AtomicHistory | Passou |
| 13 | 1 item, 607 B | 600 B assistidos + 7 B de abertura | cases9to16and20AtomicHistory | Passou |
| 14 | 607 B ao repetir | 607 B ao repetir o lote | cases9to16and20AtomicHistory | Passou |
| 15 | 607 B após rollback | 607 B | cases9to16and20AtomicHistory | Passou |
| 16 | Mais recente antes da anterior | C-3 antes de C-1, 647 B | cases9to16and20AtomicHistory | Passou |
| 17 | 4 B | 4 B | cases17to19Calendar | Passou |
| 18 | 7 B | 7 B | cases17to19Calendar | Passou |
| 19 | 127 B | 127 B | cases17to19Calendar | Passou |
| 20 | 0 itens e 11 GB | 0 itens e 11 GB | cases9to16and20AtomicHistory | Passou |
| 21 | 70 B | 70 B recebidos | cases21to24CounterContinuity | Passou |
| 22 | Reinício, sem delta | Sem delta | cases21to24CounterContinuity | Passou |
| 23 | Queda, sem delta | Sem delta | cases21to24CounterContinuity | Passou |
| 24 | Amostra inválida, sem delta | Sem delta | cases21to24CounterContinuity | Passou |

No caso 14 o método repete o lote antes de fechar o banco. A reabertura também foi exercitada após o caso 16 e em `processRestartAndLateBatch`. A virada de dia usa instantes injetados. Além da concorrência em memória na virada de domingo para segunda-feira, a instrumentação lê dois corpos reais por HTTP em uma única visita, 230 B atribuídos ao fim de 29/02/2024 e 417 B a 01/03/2024. O ensaio de resposta recusada usa 403 e 406 seguidos de nova leitura com redirecionamento. O ensaio de legenda usa o observador e a leitura em memória. A seleção e os cabeçalhos têm teste próprio. A lista de tarefas de rede geradas pelo medidor é vazia por construção. Nos casos 1 a 3 foram observadas exatamente 17 requisições no servidor de teste.

### Evidência visual

O emulador usou a interface em inglês com títulos sintéticos. O caminho em português é Ajustes → Reprodução → Consumo de dados. Navegação com direcional, OK e Voltar. As capturas mostram dados de laboratório.

| Tela | 1080p | 720p |
|---|---|---|
| Resumo | [Imagem](C19/ui/c19-1080-summary.png) | [Imagem](C19/ui/c19-720-summary.png) |
| Histórico | [Imagem](C19/ui/c19-1080-history.png) | [Imagem](C19/ui/c19-720-history.png) |
| Detalhe | [Imagem](C19/ui/c19-1080-detail.png) | [Imagem](C19/ui/c19-720-detail.png) |
| Meses | [Imagem](C19/ui/c19-1080-months.png) | [Imagem](C19/ui/c19-720-months.png) |

### Tentativas e repetições

- Na [primeira execução JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49619316881) houve falha da expectativa de pausa, 30 ms esperados e 50 ms medidos. O teste mantinha o player ativo ao retomar a coleta. A revisão seguinte cobre explicitamente vídeo parado aos 35 ms e retomado aos 60 ms, com 30 ms observados, e vídeo contínuo com a coleta desligada entre 30 e 40 ms, com 50 ms observados.
- O teste de cache `HomeEnrichmentRepositoryBoundaryTest` falhou no primeiro build remoto e na primeira suíte completa local da segunda revisão. Passou isolado e nas duas rodadas completas locais seguintes. A segunda rodada local teve uma falha em `ParallelRangeChunkLeaseTest` com 41 de 42 liberações. Na terceira rodada passaram 3.982 de 3.983, com o teste externo de MP4 sem extensão ignorado como na C18. Nenhuma asserção desses dois testes foi alterada.
- Na primeira rodada Android, cinco casos de vídeo ficaram em preparação e o teste de Favoritos excedeu o prazo. Na revisão seguinte foram aprovados 53 testes da suíte principal e a navegação foi repetida em 720p. O ambiente de reprodução, os critérios de timeout e a biblioteca de mídia foram mantidos.
- No [primeiro laboratório](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49619305423), dois runners também encontraram HTTP 429 no Maven Central e o filme com leitura paralela parou na busca inicial em 690 s com a coleta desligada. O laboratório passou a aceitar o espelho do Google quando o Maven retorna esse erro. O controle continua com o código da C18.
- No [segundo build](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49622539965) foram aprovados FullDebug, FullRelease dirigida e TMDB no APK minificado. SHA da revisão `5aeb47212583ff34ff3c270eb42a4022848d48a9`. O APK sem assinatura tinha SHA-256 `71b7446d8e56d62cd666fc8264f3e31fb7c57ff9e38f7d6ea591dfd8a1e93d00`. Essa revisão não foi enviada ao assinador.
- No [segundo laboratório](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49621621384) dessa mesma revisão houve duas falhas em 165 execuções de 70 métodos. O filme paralelo com medidor ligado excedeu o prazo na busca final em 462 s, em preparação, com o primeiro quadro já observado. O mesmo teste passou na suíte principal. O teste de uma hora com a coleta ligada chegou ao fim da reprodução com uma tentativa e 125 operações do gravador. A amostra aos 3.667.998 ms tinha 187.926.024 B no observador tardio do ensaio, 0 ms de interrupção e um quadro descartado. O medidor tinha zero bytes. A origem de teste podia usar um endereço de rede privada do emulador. A nova instrumentação inclui explicitamente o host do servidor sintético e o endereço da interface, além de registrar o estado inicial do contador. A hipótese sobre a causa é limitada pela ausência desse registro na rodada anterior.
- As [evidências da segunda rodada](C19/initial/) preservam XML, resultados por método, eventos e planilhas. A [tabela de aberturas](C19/initial/stats.csv) tem 48 por modo, 144 ao todo. Nos 48 casos com medição, 1.380.970 B por abertura corresponderam aos corpos de mídia. Houve zero interrupções. O primeiro quadro com grade em domínios distintos teve medianas de 302,5 / 343 / 393,5 ms em C18 / desligado / ligado, com 4 amostras por condição e 13 consultas A e 13 AAAA por abertura. O DNS mediano nessa ordem foi 153 / 152,5 / 203 ms. Essa diferença motivou nova comparação.
- Na rodada seguinte, só a instrumentação e o script de pares mudaram. Em caso de uma única falha de prazo em `c17MovieParallel` na seleção de VOD, o script conserva a tentativa e repete a seleção completa com instalação limpa, mesma revisão e mesmos prazos. O novo teste `dashManifestAndMediaAcrossMeterPause` percorre o manifesto MPD em uma fonte HTTP real, valida bytes do corpo lido na fonte de mídia e exercita a preferência e a exclusão durante a mesma visita. Os corpos de tamanho controlado dessa prova exercitam transporte e persistência, sem decodificação DASH.

## Identidade dos aplicativos instalados

Os APKs instrumentados são FullDebug, com pacote `com.nuviodebug.com`. O hash instalado é medido na aplicação alvo e confrontado com o APK da árvore correspondente em cada rodada. A [planilha de instalações](C19/installed.csv) registra a revisão da árvore e a preferência da candidata. A C18 não tem a preferência. A revisão embutida do APK de entrega é verificada separadamente. Os comandos do workflow dependem da revisão na ponta da branch na hora do disparo.

Os scripts `scripts/c17/gerar-midia.sh`, `live.sh` e `validar.py` geram áudio e vídeo sintéticos e conferem intervalos. O roteiro `scripts/c17/lab.sh` cria uma segunda árvore em `66be904d2888d582d42b81f40e8882ac7f6b1dd8` e compara os arquivos. Em aberturas e pares, as três condições de cada job usam os mesmos arquivos no mesmo emulador. Nos ensaios de uma hora e de estresse há emuladores separados. Nas rodadas iniciais, a geração em cada runner produziu diferenças de hash entre máquinas. Na revisão final, um único job gera e valida a mídia. Os nove emuladores usam esse mesmo conjunto, com [hashes por job](C19/media.csv). O MP4 usado nos pares tem sua [prova de transporte](C19/transport.json). O [arquivo de eventos](C19/events.txt.gz) contém os registros técnicos filtrados, com uma identificação da rodada por linha. Nenhum APK foi colocado no histórico Git.

### Repetição anterior ao fechamento

A revisão `e0d4107711a3867fd156511fe63290ef3a995d08` passou no [build](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49655117264) e no [emulador](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49655110569), com 166 execuções Android de 71 métodos. Os [dados brutos da repetição](C19/repeat/) mostram o filme paralelo aprovado e a hora ligada com 188.847.230 B na visita, uma tentativa, zero interrupções e zero quadros descartados. O observador do laboratório foi inscrito quando a visita já acumulava 1.019.441 B, inclusive parte de uma carga ainda em andamento.

Na revisão manual da [preferência efetiva](C19/repeat/installed.csv), `boundary/off` usou a coleta ligada. O seletor conferia o sufixo `-off` e a rodada usava uma barra antes de `off`. Esses dois resultados foram descartados como prova de coleta desligada. A repetição final usa `boundary/edge-off`, com verificação da preferência gravada, e um único gerador de mídia para todos os jobs. A instrumentação mede o avanço do relógio de áudio nos dois aplicativos. Houve nova comparação em três blocos de aberturas. A versão de produção permaneceu idêntica no código-fonte desde `5aeb47212583ff34ff3c270eb42a4022848d48a9`. O SHA embutido e as evidências de cada build pertencem somente àquela revisão.

### Tentativa com resolução DNS e verificação de CPU

No [primeiro ensaio de pares da revisão final](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49663996566/job/152970387644), as 45 execuções de VOD passaram. Em seguida, todos os 24 casos de janela, incluindo os da C18, observaram início e fim de DNS na tentativa inicial. A duração mediana foi zero e o máximo foi 11 ms. A asserção do cenário proíbe até mesmo o evento de início. O [XML parcial](C19/dns/android.xml) e os [eventos](C19/dns/events.txt.gz) registram essa falha. O controle também apontou DNS, sem o medidor. Não há informação suficiente para atribuir os eventos à rede externa. A repetição do job foi disparada na mesma revisão depois da conclusão dos três ensaios prolongados, mantendo o critério.

Para investigar CPU com a opção desligada, o teste no computador isolou a operação sincronizada `UsageVisit.receive` com leitura do relógio. Seis amostras de dois milhões de chamadas por combinação, após aquecimento e com ordem alternada. As medianas de CPU da thread para leituras de 1 e 8.192 B foram 37,84 e 36,98 ns desligada e 124,79 e 114,60 ns ligada. O teste confere o volume ao fim de cada amostra. [Código](C19/CounterCost.java) e [dados](C19/cost.csv). Para reproduzir, compilar FullDebug, definir `KOTLIN_STDLIB` com o caminho do JAR do Kotlin e executar com JDK 17 ou mais recente.

```bash
java -cp "app/build/tmp/kotlin-classes/fullDebug:$KOTLIN_STDLIB" docs/optimization/tcl-p755/C19/CounterCost.java
```

Na hora saudável, a CPU do processo foi maior no emulador desligado em três rodadas, inclusive 163,1 ms/s na final frente a 78,9 ms/s na C18 e 90,3 ligada. O processo inclui decodificação, servidor local, testes e interface. No estresse da revisão final, as medianas dos 11 cenários foram 117,9 / 85,6 / 69,2 ms/s em C18 / desligada / ligada. Os valores mudaram de ordem. O contador pausado rejeita a leitura antes da soma e a sessão desligada não tinha gravação periódica ativa. A prova na JVM exclui o listener, a interface, o banco e os custos específicos do Android. Ela não permite quantificar o custo total em ARM32. A diferença na hora permanece inconclusiva, sem interrupção ou queda de quadros associada.

Na [segunda tentativa dos pares](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49663996566/job/153015618717) as consultas DNS deixaram de aparecer. O ensaio `delayInsideWindow` da segunda dupla, com a opção desligada, atingiu o limite de 45 s. O player estava pronto, sem erro reportado, com áudio e vídeo selecionados. O teste exigia também o evento de fim da interrupção. O estado final, sozinho, não determina se o atraso causou interrupção. As demais 179 execuções passaram. [XML](C19/timeout/android.xml), [janelas](C19/timeout/windows.csv) e [registros](C19/timeout/events.txt.gz) preservam os resultados. A repetição seguinte manteve os prazos e a verificação de DNS.

### Limites das provas

- A instrumentação usa vídeo sintético HLS e MP4, HTTP local e endereços admitidos somente na variante de teste. O filtro de produção foi testado separadamente. A rota HTTPS compartilha a fábrica e preserva TLS. Não houve ensaio integrado com credenciais, TorBox 4K, BestCine ou Fênixtv. Um MPD válido foi processado pelo parser DASH, com leituras de corpos controlados. A decodificação adaptativa do laboratório usa HLS.
- O número do perfil foi reutilizado entre contas sintéticas, visitante, conta ainda sem vínculo e perfil recriado com novo vínculo. Os testes de banco conferem o isolamento e a recusa do lote tardio. A prova cobre a camada local. Não foi feita uma sequência de logins remotos numa instalação doméstica. O ensaio de pausa usa leituras na mesma visita e a preferência real do gravador.
- A recuperação combina fechamento e reabertura de banco com lote ainda ativo, rollback e reenvio. Não se provocou falta física de espaço nem foi feita uma reinicialização física da TV. O teste de mudança de inicialização usa amostras simuladas do UID. A virada civil usa horários injetados. Uma troca real de fuso ou de relógio durante uma sessão permanece uma verificação de campo.
- Os testes de capturas cobrem o controle direcional, o resumo, o histórico, o detalhe e o gráfico em duas resoluções. Os limites de quantidade e as exclusões também têm prova de persistência. Ações destrutivas no controle, acessibilidade com todas as escalas de fonte e restauração de foco em todos os estados merecem conferência na TV.
- Não há medição de velocidade contratada nem taxa média por título. O tempo assistido exclui pausa e espera, durante as quais ainda pode haver leituras. A janela do contador do app é limitada ao processo e pode conter dados de outros perfis. O acesso depende do perfil principal. O volume do provedor pode ser diferente.

### Conferência física sugerida

Atualizar sobre a C18 sem apagar dados. Conferir login, perfil, Favoritos, Recentes, preferências, DNS e início da coleta. Testar ESPN por 75 a 90 minutos e SporTV por até três horas no BestCine, comparando outra sessão no Fênixtv. Se houver interrupção, observar por 30 segundos e salvar os dois diagnósticos em Ampliado + Técnico antes de trocar de conteúdo. Testar retrocesso em filme 4K pelo TorBox, toques curtos em um episódio e uma nova abertura deliberada. Conferir histórico e total depois de reiniciar a TV.

## Resultado das suítes finais

Revisão `0f57e118f6e3a5b9816285456e9ddbc0df67a770`. O [build](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49664002047) e o [laboratório](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49663996566) foram disparados separadamente por `workflow_dispatch` na branch `nuviotv-tv-p755`. Os dois terminaram com sucesso. O [terceiro ensaio dos pares](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49663996566/job/153042407623) aprovou as 45 execuções de filme e série e as 24 de janela. Houve conferência da preferência nas 41 instalações, incluindo agora `edge-off` desligado. Os dez arquivos sintéticos coincidiram entre todos os nove jobs do Android.

| Suíte | C18 | C19 | Variação |
|---|---|---|---|
| [FullDebug](C19/debug.xml) | 3.975 aprovados, 1 ignorado | 3.982 aprovados, 1 ignorado | +7 |
| [FullRelease dirigida](C19/release.xml) | 427 aprovados | 434 aprovados | +7 |
| [Android TV API 36](C19/android.xml) | 122 execuções, 61 métodos | 180 aprovadas, 73 métodos | +58 execuções, +12 métodos |

A [comparação por método](C19/methods.csv) usa o XML principal da C18, com 118 execuções. Seu [XML adicional](C18/repeat-android.xml) acrescentou quatro repetições sem novos métodos. Todos os métodos anteriores estão presentes. O caso externo ignorado de MP4 sem extensão continua ignorado. Os 12 métodos novos de Android são os 11 do medidor e a navegação do painel. As 180 execuções finais incluem 56 da suíte principal, uma repetição em 720p, 18 lotes de aberturas, 33 execuções de estresse, três sessões longas, 45 de VOD e 24 de janelas. As tentativas anteriores são apresentadas à parte.

## Comparação no Android TV

### Aberturas

O primeiro quadro aparece em milissegundos, na ordem mediana / p95 exploratório / máximo. A variação usa as medianas de cada modo frente à C18. Em doze observações, o p95 por posto mais próximo coincide com o máximo.


| Cenário | n por modo | C18 | C19 desligada | C19 ligada | Δ desligada | Δ ligada |
|---|---|---|---|---|---|---|
| Fria | 60 | 220,5 / 422 / 795 | 216,0 / 402 / 663 | 224,0 / 439 / 466 | -2,0% | +1,6% |
| Aquecida | 60 | 163,0 / 254 / 262 | 184,5 / 264 / 323 | 178,0 / 226 / 275 | +13,2% | +9,2% |
| Grade, domínio compartilhado | 12 | 313,0 / 406 / 406 | 301,0 / 359 / 359 | 316,5 / 342 / 342 | -3,8% | +1,1% |
| Grade, domínios distintos | 12 | 483,5 / 572 / 572 | 395,0 / 451 / 451 | 475,0 / 541 / 541 | -18,3% | -1,8% |

As [432 aberturas](C19/openings.csv) são três repetições de dois lotes de 24 por condição no mesmo emulador. O primeiro bloco usou a ordem C18, desligado, ligado, ligado, desligado, C18. Nos dois seguintes, as condições mudaram de lugar para equilibrar a ordem. Os [resultados por cenário](C19/stats.csv) incluem DNS, início de reprodução e o evento de avanço do relógio de áudio. O emulador opera com a saída sonora desativada. O evento indica avanço do player, sem comprovar som no alto-falante.

| Mediana de início de áudio (ms) | n por modo | C18 | Desligada | Ligada | Δ ligada − C18 |
|---|---|---|---|---|---|
| Fria | 60 | 471,5 | 483 | 462 | −9,5 |
| Aquecida | 60 | 413 | 451,5 | 437,5 | +24,5 |
| Grade compartilhada | 12 | 573,5 | 613 | 490 | −83,5 |
| Domínios distintos | 12 | 769 | 722 | 809,5 | +40,5 |

Na grade com domínios distintos, a diferença frente ao controle das rodadas anteriores mudou de sinal. As medianas por bloco variaram de 404 a 540,5 ms no controle e de 429 a 511 ms com coleta. O DNS mediano foi 203 / 198 / 246,5 ms. As medianas de CPU do processo foram 383 / 407 / 374 ms. A simulação de DNS adiciona 100 ms por consulta sob concorrência, com até quatro ativas. A variação impede atribuir a diferença de latência à contagem.

Na condição aquecida, a mediana subiu 21,5 ms com a coleta desligada e 15 ms ligada. O p95 ligado foi 226 ms contra 254 ms no controle. A mediana ligada por bloco caiu de 185 para 178 e 156 ms, enquanto o controle variou de 148 a 166 e 173 ms. Na [repetição anterior](C19/repeat/stats.csv), as medianas foram 169 / 159,5 / 169 ms. Os dados não demonstram uma melhora nem isolam uma penalidade constante do observador. O teste de aberturas desligado não cria uma visita. Os testes pelo controlador real também cobrem o código que pausa o contador. Houve zero quadros descartados no controle e dois em cada modo da candidata, em 144 aberturas por condição.

Em cada abertura, duas playlists e três segmentos. A grade acrescenta oito capas e quatro consultas ao catálogo. Com a coleta ligada, houve igualdade entre mídia servida e observada nas 144 amostras. Foram 1.379.842 B por abertura, independentemente da grade. Não houve espera após o início. As medianas de pares A e AAAA por condição foram 1, 0, 2 e 13, respectivamente, nos quatro cenários. Nenhuma função do medidor faz consulta DNS ou pedido de mídia. A classificação de endereço usa somente o host já conhecido.

### HLS prolongado

| Uma sessão por modo | C18 | C19 desligada | C19 ligada | Δ ligada − C18 |
|---|---|---|---|---|
| Tempo do ensaio (ms) | 3.670.118 | 3.671.325 | 3.670.278 | 160 |
| CPU do processo (ms/s) | 78,86 | 163,06 | 90,31 | 11,45 |
| PSS mínimo (KiB) | 379.142 | 380.433 | 380.620 | 1.478 |
| PSS máximo (KiB) | 417.781 | 407.465 | 401.262 | -16.519 |
| Reserva mínima amostrada (ms) | 20.444 | 19.826 | 19.538 | -906 |
| Interrupção (ms) | 0 | 0 | 0 | 0 |
| Quadros descartados | 0 | 0 | 0 | 0 |
| Corpos no coletor de eventos (B) | 187.312.768 | 187.312.768 | 187.312.768 | 0 |

A sessão com medidor registrou 188.693.070 B, uma tentativa, 125 operações do gravador e arquivo principal de 49.152 B ao final. Na sessão desligada, 0 B e 2 operações. Esse contador de operações inclui controle de preferência e transições. Ele não mede chamadas fsync. O tamanho final do banco inclui o esquema. A sessão sem interrupção cobre pelo menos 61 minutos após o início, em 180p. O arquivo [live.csv](C19/live.csv) contém o tempo de cada ensaio, contadores de áudio e vídeo, CPU e memória. Em máquinas diferentes, uma amostra por condição não permite estimar consumo adicional de CPU na TV.

O coletor antigo começa após o player já estar tocando e soma cargas concluídas ou canceladas desde a inscrição. O medidor acompanha a fonte desde a abertura. As janelas de observação são distintas. Não há soma dos dois contadores. Esta mídia sintética não permite prever o volume de um canal comercial nem o de um filme 4K.

### Estresse

Interrupções em ms, uma execução de cada cenário por modo. Os estímulos incluem ausência ou atraso no corpo e nos cabeçalhos, pressão de memória, áudio separado, playlist congelada e seleção adaptativa até 360p.

| Cenário | C18 | Desligada | Ligada | Δ ligada − C18 | B do medidor |
|---|---|---|---|---|---|
| memory | 0 | 0 | 0 | 0 | 5522724 |
| slow | 0 | 0 | 0 | 0 | 7363632 |
| adaptiveLong | 3197 | 3167 | 3202 | 5 | 22650132 |
| audio | 0 | 0 | 0 | 0 | 5679888 |
| adaptiveLongDeclared | 3095 | 3366 | 3113 | 18 | 22452807 |
| healthy | 0 | 0 | 0 | 0 | 5522724 |
| body | 0 | 0 | 0 | 0 | 5522724 |
| headers | 0 | 0 | 0 | 0 | 5522724 |
| freeze | 0 | 0 | 0 | 0 | 5523482 |
| adaptiveBrief | 0 | 0 | 0 | 0 | 22650511 |
| adaptiveBriefDeclared | 0 | 0 | 0 | 0 | 22650511 |

### Perda e atraso da janela ao vivo

| Mediana de 3 por modo | C18 | Desligada | Ligada | Δ ligada − C18 |
|---|---|---|---|---|
| Atraso · retomada (ms) | 6.279 | 7.942 | 6.323 | 44 |
| Atraso · tentativas | 1 | 1 | 1 | 0 |
| Atraso · relógio de áudio (ms) | 1.476 | 1.375 | 1.216 | -260 |
| Perda · retomada (ms) | 10.161 | 10.286 | 10.153 | -8 |
| Perda · tentativas | 2 | 2 | 2 | 0 |
| Perda · relógio de áudio (ms) | 527 | 643 | 755 | 228 |

A planilha de [janelas](C19/windows.csv) inclui os 18 casos principais e seis limítrofes. A coluna lookups conta buscas de novas fontes. O ensaio usa o servidor do emulador e as aberturas aquecidas conferem o caminho sem nova consulta DNS. As colunas de progresso, áudio e vídeo cobrem pelo menos 30 s após a retomada. O diagnóstico original fornece o número de tentativas e o medidor da C19 registra o total por visita. Os testes de erro 1002 e os estímulos sintéticos não diagnosticam um incidente específico de um canal real.

### Filme e série

A planilha de [posição e mídia](C19/vod.csv) contém os eventos de retrocesso. A seleção de VOD executa os 15 métodos c17 de ProductionPlaybackRecoveryTest em cada condição. A suíte principal também os executa. As linhas abaixo mostram o caso persistente da série em ms.

| Fase · salvo / player | C18 | Desligada | Ligada | B acumulados ligados |
|---|---|---|---|---|
| before | 690444 / 691045 | 690480 / 691057 | 690448 / 691059 | 948498 |
| early-refusal | 691055 / 462000 | 691057 / 462000 | 691059 / 462000 | 948624 |
| after-refusal | 691055 / 462000 | 691057 / 462000 | 691059 / 462000 | 948624 |
| resumed | 691055 / 691342 | 691057 / 691507 | 691059 / 691509 | 1461621 |
| stable | 691055 / 696603 | 691057 / 696714 | 691059 / 696722 | 2248391 |

O destino recusado próximo de 7min42s aparece na posição do player. A posição anterior próxima de 11min31s continua salva até a retomada em fonte válida. A prova inclui o 406 transitório, a troca de fonte após 406 persistente no filme e na série, o retrocesso saudável, as sequências curtas de retroceder e seta esquerda e o filme com leituras paralelas. A soma acumulada inclui a preparação, as tentativas e o que foi lido durante a reprodução. Uma busca em modo com cache ainda pode pedir trechos ausentes. A comparação de cache integral e parcial com intervalos determinísticos fica nos testes diretos da fonte.

A variação entre o início das buscas e o estado estável no teste de filme com medidor foi 1.376.953 B no modo saudável, 1.457.795 B com cache e 1.377.123 B com leituras paralelas. Há leituras em andamento e intervalos de reprodução diferentes. Não é possível inferir uma economia fixa por retrocesso. O teste direto de releitura integral acrescentou 0 B de rede.

Na hora ligada, a primeira amostra do medidor já tinha 1.380.302 B. Os 187.312.768 B adicionais no observador tardio levam a exatamente 188.693.070 B. Esse valor equivale a 410 segmentos de 459.848 B e 410 playlists de 379 B. O servidor registrou 411 entradas de segmento e 412 de playlist, incluindo duas entradas para a sequência inicial 102. A chegada de um pedido ao servidor não comprova leitura do corpo inteiro na fonte. Sondagens e cancelamentos fora da camada medida podem produzir diferenças. As aberturas de comparação controladas, por sua vez, conferiram corpos completos na mesma camada.

## Distribuição ARM32

- Pacote `com.nuvioplus.tv.tclp755`, versão `1.2.0-beta.4-tcl-c19`, código 1104. A [tag leve](https://github.com/maurotrindade77/NuvioTV-Plus-/tree/tcl-p755-candidato-19) aponta diretamente para `0f57e118f6e3a5b9816285456e9ddbc0df67a770`. A C18 era a publicação de maior código, 1103.
- [Build 49664002047](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49664002047). Artefato sem assinatura 16940385483, expiração 22/12/2026 às 22h50min45s UTC. APK de 72.357.214 B. SHA-256 `0e18bfe3d17d653a5d66c2e5b9d2ffdb98b0dacdd133d94999af2fa5c6a5023c`. O workflow gera recibo e resumo a partir do mesmo arquivo. A verificação local recalculou o hash e comparou com o recibo. Configuração de login, bibliotecas, verificação de Matroska após R8, ausência de atualizador e TMDB no APK minificado passaram no workflow.
- [Assinatura 49691730929](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49691730929). Ator e responsável pelo disparo `maurotrindade77`. Tag protegida `tcl-signing-v3`, SHA `f743d3c7edfecdf53a0faee33d4232cdd5189532`, ambiente `tcl-p755-signing`. Artefato assinado 16950983780, expiração 23/12/2026 às 01h20min07s UTC. O APK assinado tem 72.454.641 B. SHA-256 `f0bc037275f43a9a3eeb7a2bb43b2c099fe53057c65a87e57db6825ba7e5dc48`. Único certificado SHA-256 `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d`.
- [Upload 49691859058](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49691859058) pelo manifesto `fe962a81e78eefebb5c698e5528e543ccb094495`. A pré-release de ID 484120356 usa o SHA completo do aplicativo como destino.
- [Pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-19) com [um único APK público](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-19/NuvioTV-Plus-TCL-P755-Candidato-19.apk), ativo 888035240, estado `uploaded`. Download sem autenticação com redirecionamento HTTPS e resposta HTTP 200, em 16/12/2026 UTC. Comparação byte a byte com o arquivo assinado, verificação do SHA-256, revisão embutida em META-INF, certificado único, alinhamento, pacote, versão e 28 binários ELF32 ARM. Nenhuma outra ABI, permissão de instalação de pacotes ou modo depurável. [Recibo](C19/recibo.json) e [saída das verificações](C19/verificacao.txt).

O pacote e o certificado coincidem com a C18 e o código é superior. Isso comprova a compatibilidade binária esperada para atualização. Não havia aparelho de laboratório ARM32 disponível. Os ensaios no emulador x86_64 não instalam o APK público sobre a C18. A atualização com os dados existentes depende da verificação física.

```bash
apk=NuvioTV-Plus-TCL-P755-Candidato-19.apk
curl -q -fsSL 'https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-19/NuvioTV-Plus-TCL-P755-Candidato-19.apk' -o "$apk"
sha256sum "$apk"
python3 scripts/verify_tcl_arm32.py "$apk"
aapt2 dump badging "$apk"
zipalign -c -P 16 4 "$apk"
apksigner verify --verbose --print-certs "$apk"
```
