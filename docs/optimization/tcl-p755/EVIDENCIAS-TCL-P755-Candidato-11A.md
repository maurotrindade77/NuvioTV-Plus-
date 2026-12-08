# NuvioTV Plus TCL P755 · complemento do A11

A branch `nuviotv-tv-p755` estava em `cbd189649a8b1042546925d36e0a4411bbc636a2`. Entre a revisão compilada do A11 original (`3947f54066c8135bfbdf1c264ffaea73b5f526e2`) e essa base havia ajustes de testes, automação e documentação. O código de produção da base correspondia ao do APK original. As evidências anteriores continuam disponíveis. [Relatório do A11](EVIDENCIAS-TCL-P755-Candidato-11.md)

## APK e execução

- C11A `1.2.0-beta.4-tcl-c11a` (`1096`), `com.nuvioplus.tv.tclp755`, FullRelease universal minificado para `arm64-v8a`, `armeabi-v7a`, `x86` e `x86_64`.
- Revisão compilada `932a83d46e085122baa77585f155c5faa33566f5`. [Build](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48058638051)
- O artefato sem assinatura tem SHA-256 `85d211e231f278272fcdea3b10194a22c52e00eff83a12d3d2375fdd58ea62da`. [Artefato do Actions](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48058638051/artifacts/16168228144)
- O job protegido do GitHub Actions conferiu duas vezes a assinatura com o certificado do C10/C11 de SHA-256 `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d`. A criação da release retornou HTTP 403 nas duas execuções, inclusive com a tag `tcl-p755-candidato-11a` já criada no SHA compilado. O rascunho foi criado pela conexão do repositório. [Primeira execução](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48173627271) · [Segunda execução](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48175244545)
- O novo workflow assinou o mesmo FullRelease em `tcl-p755-signing` sob a tag protegida `tcl-signing-v2`. O Actions anexou o artefato já assinado ao rascunho e a conexão do repositório tornou a release pública. O APK único tem SHA-256 `31ea02352cb91f7fe9018dc7cab2eab8e7bc0dba26749e9ab5f96f41d941ad97`. [Assinatura](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48179244269) · [Upload](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48179659664) · [Download do APK](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-11a/NuvioTV-Plus-TCL-P755-Candidato-11A.apk)
- O arquivo baixado pelo link público passou por nova verificação do SHA-256, do certificado e signatário único, do alinhamento, do pacote, da versão, das quatro ABIs e do commit embutido.
- O workflow verificou pacote, ausência do atualizador, configuração pública de login, TMDB e notas e os membros de reflexão Media3 no APK minificado. O APK sem assinatura já está disponível para o job protegido. O artefato expira em 15 de dezembro de 2026, às 09h52, no horário de Brasília.
- A tag original permanece em `3947f54066c8135bfbdf1c264ffaea73b5f526e2`, com o APK original de SHA-256 `82d5f3e56dbe82b864355c67c0f5329f29854fd9f577aa0179e7db8f4af3e69e`. [Release A11](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-11)
- Baseline JVM do Clear registrou a falha esperada na lista automática depois da ação. A prova JVM da janela HLS móvel também falhou antes da correção porque o incidente permanecia ativo. Na validação dirigida passaram 42 testes e a compilação Android. A execução `48048664774` foi cancelada durante a etapa JVM após a reprodução adicional de HLS. A execução `48049334934` gerou um FullRelease válido, mas o runner cancelou a etapa Android antes de instalar os testes. O workflow foi separado para produzir um build concluído aceito pelo assinador.
- JVM final com `./gradlew -PtclUnsignedRelease=true :app:testFullDebugUnitTest :app:testFullReleaseUnitTest` e os filtros definidos no workflow. testFullDebugUnitTest: 3904 testes, 0 falhas, 0 erros, 1 ignorado. testFullReleaseUnitTest: 365 testes, 0 falhas, 0 erros, 0 ignorados.
- Android com `bash scripts/test-tcl-android-fixtures.sh` e `:app:connectedFullDebugAndroidTest` no Android TV API 36 com KVM. O executor Cloud local retornou `3` em `emulator -accel-check` por falta de `vmx`/`svm`. O emulador executou 12 casos. 12 passaram, 0 falharam e 0 foram ignorados. [Execução Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48064029021) [XML e logs do Android TV](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48064029021/artifacts/16170147161)

A primeira execução instrumentada aprovou 9 de 11 casos. Os dois restantes usavam a atividade de entrada do app, que podia trocar a tela durante o teste. A atividade exclusiva da variante debug eliminou essa interferência. A rodada seguinte expôs duas suposições da fixture sobre sondagem de startup e renderização. A preparação e as esperas foram ajustadas nos testes. A rodada seguinte aprovou 10 de 12, com evidência do painel de fontes e de renovação até a troca para HLS. Faltaram a confirmação de estabilidade e o cancelamento após abrir o painel. [Primeira execução](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48055897017) · [Rodada com atividade debug](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48058638064) · [Rodada com casos separados](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48061296610)

O Android foi testado em `1970b11a79b82efea8dbe048fe8fed0c67b15c7f`. Esses ajustes de testes não mudaram o código de produção da revisão compilada.

## Matriz de correções e provas

| ID | Resultado e limite da evidência |
| --- | --- |
| P1 | READY tunneled e primeiro quadro real agora passam pela mesma confirmação de continuidade. A prova de `PlayerStartupPlaybackPolicyTest` mantém indicador e diagnóstico abertos no clipe, confirma o retorno live e preserva startup normal. A decisão de iniciar pausado foi preservada. O primeiro quadro tunneled no hardware depende da TCL. |
| P2 | O Add-on e a página do fallback têm estado independente da apresentação. Seleção explícita de Add-on ainda define a lista automática e a expansão da lista histórica sem filtros continua disponível. A prova usa o dispatcher e `StreamFallbackSession` após seleção, paginação e Clear com 258 entradas. |
| A1 | A fixture reabriu a mídia de forma controlada. O ExoPlayer chegou a ENDED sem erro. O listener, o coordenador e o repositório do app renovaram a fonte. O segundo clipe chegou a ENDED na mesma sessão sem exceder uma consulta dirigida no intervalo de um minuto. Os contadores separam mídia, consultas, sondagens, trocas e reaberturas injetadas. A medição individual de prepare e release ficou pendente. A prova JVM reproduziu a janela HLS móvel que mantinha o marcador relativo fixo. A recuperação agora compara a posição na linha do tempo que avança com a janela. O orçamento por fonte continua ativo depois do progresso estável. |
| A2 | O despacho de fim e o coordenador no teste JVM renovam um VOD substituto a partir do seek mais recente (31 s), com um pedido de fonte. Os controles cobrem curta isolada, conteúdo desconhecido e fim normal. O teste de continuidade distingue evento finito. A camada de gravação/autoplay e um VOD real servido por add-on ainda precisam de uma prova integral. |
| A3 | A fixture HLS confirmou zero consultas extras e zero sondagens no trecho saudável inicial, com geração de transporte estável. |
| A4 | A prova de renovação cobre candidato ambíguo, origem de add-on diferente, URL idêntica ou com fragmento e a recusa de resultado `networkResponse=false` (cache/304). O histórico A→B→C e a recusa de repetir A/B foram testados na política, e os testes HTTP de transporte exercitam redirecionamentos entre três origens e não propagação de credenciais. A cadeia completa com 304 real e last-link ligado/desligado no mesmo cenário ficou sem prova conjunta. |
| A5 | O teste de rede JVM simula rede ausente, Wi-Fi sem validação, retorno, callback antigo e a janela de 10 s para LAN. A prova Retrofit observa o encerramento de um corpo em leitura. Os testes do factory provam revogação do transporte antigo e continuidade de paralelismo autorizado. Troca de perfil, episódio, fonte e saída foram exercitadas em partes, sem uma sessão integral de Android com contagem de todos os corpos por transição. |
| A6 | O watchdog real, com player simulado e relógio controlado, ignora startup, pausa, preview e seek recente. O avanço cancela um reparo pendente. A segunda espera sem avanço provoca um `stop`/`prepare` sem busca de fonte. O travamento com ExoPlayer real e rede física fica para teste de campo. |
| A7 | Os testes do dispatcher e coordenador cobrem toggle em buffering, comandos explícitos, pausa durante espera, posição e janela live. A prova de VOD preserva a posição pós-seek. A reaplicação de faixas durante reconstrução foi verificada por leitura do caminho existente e ficou sem cenário com múltiplas faixas reais. |
| A8 | O teste no coordenador combina 429 e 503, `Retry-After: 6`, retorno do Wi-Fi e seis cliques. Cada resposta gera um `prepare` após o prazo e zero buscas de fonte. A suíte de transporte verifica recusas TLS, limites e cadência. DRM permanece no caminho terminal existente, com evidência de inspeção e regressões JVM. |
| B9 | Projeção cruzada testada com mais de 100 entradas antes da paginação, contagens no universo total e resultado vazio. A suíte JVM cobre idioma e qualidade desconhecidos e preservação de seleções com badges tardios. O teste Android exercita o foco em resultados progressivos. A prova do PlayerScreen sobre vídeo aplicou a projeção de 108 fontes com 105 correspondências e página de 100. |
| B10 | Abrir o painel consultou a fonte. Aplicar e limpar filtro via D-pad manteve a mesma instância, geração, URL e intenção de reprodução, com zero consultas extras e zero sondagens. A fixture conferiu a identidade do player e a geração, sem instrumentar prepare e release individualmente. |
| B11 | Os testes de foco percorreram as linhas com D-pad, verificaram fonte atual, atualização progressiva e ação de limpar. A captura 1920×1080 usa duas fontes da fixture e mostra a marca Playing na fonte atual. Ficaram sem cenário visual os nomes longos e a segunda imagem depois do filtro. [Captura](TCL-P755-Candidato-11A-filtros.png) |
| C14 | A abertura de painel agora cancela o preview ExoPlayer quando o painel aparece, mesmo antes do próximo evento de tecla. O PlayerScreen recebeu tecla segurada com cinco eventos, reversão, ACTION_UP cancelado e abertura de painel com mídia H.264/AAC. A posição e a pausa ficaram preservadas. O sincronismo audiovisual ainda depende da TCL. A perda de foco isolada com preview ativo e a troca de tentativa durante preview ainda precisam de cenários separados. |
| D17 | O repositório real foi exercitado com configuração ausente e com endpoints configurados. Há provas controladas de erro no serviço primário, recuperação de 503, resposta do fallback, uma consulta coalescida e cache. Com o repositório real e um servidor controlado, a nota 7,3 atribuída à mesma temporada e episódio apareceu nos cartões e na grade. A resposta pública do SeriesGraph para Os Anéis do Poder retornou HTTP 200, oito episódios na temporada 1 e 7,3 no S1E1 (`tt9788618`). O proxy recusou a conexão HTTP CONNECT ao provedor primário com 403. A nota de `meta.videos` preserva a precedência implementada no ViewModel, sem prova de navegação completa do add-on. |

A prova de layout no Android TV exibiu o IPv6 longo, a rota alternativa e o tempo de consulta sem corte. As regressões de memória, Coil, DASH, DNS e consentimento HTTP/HTTPS passaram no fluxo de testes.

A confirmação na TCL P755 inclui a retomada real do SporTV/BestCine, a recuperação após mudança de rede, o sincronismo com avanços e retrocessos rápidos, a seleção de faixas e as notas reais em cartões e grade. A prova de laboratório não identifica a causa da advertência do provedor.

## Contadores da fixture Android

```text
healthy media=1 extraLookups=0 extraProbes=0 rebuilds=0
warning endedWithoutError=true directedLookups=1 renewedLive=true
recovery media=40 directedLookups=1 probes=4 swaps=1 injectedReopens=2
filters total=108 matched=105 page=100 extraLookups=0 probes=0 rebuiltPlayers=0 swaps=0
```

## Configuração única da assinatura protegida

1. Em **Settings → Rules → Rulesets → Proteger tag de assinatura TCL**, adicione `tcl-signing-v2` como alvo exato e mantenha a proteção de `tcl-signing-v1`. A regra permanece ativa, com **Restrict updates** e **Restrict deletions** e sem bypass. A tag nova deve apontar para o assinador `39c6a096dc8dafda9c8d96c68c475813cce780d0`.
2. Em **Settings → Environments → tcl-p755-signing**, permita apenas a tag `tcl-signing-v2` em **Selected branches and tags**. Para a publicação automática aprovada pelo proprietário, desmarque **Required reviewers** e mantenha o bypass administrativo desabilitado. Os secrets `TCL_SIGNING_P12_BASE64` e `TCL_SIGNING_PASSWORD` já passaram pela verificação do certificado.
3. Dispare o workflow na tag protegida com a identidade `maurotrindade77`. O job confere essa identidade, a tag, o build, o SHA do APK e o certificado. O APK assinado e o recibo ficam no artefato `tcl-full-release-signed`. O job de upload baixa o artefato da execução protegida e confere o recibo antes de anexar o APK ao rascunho. A conexão do repositório publica a release após conferir o arquivo anexado.

O ajuste do ruleset pela conexão do Cloud retornou HTTP 403. O proprietário concluiu a configuração inicial no GitHub, e a assinatura em `tcl-signing-v2` passou sem aprovação manual por execução.

O workflow na tag protegida recebe `tcl_signing_mode=publish`, `tcl_build_run`, `tcl_source_sha`, `tcl_unsigned_sha256`, `tcl_candidate_tag=tcl-p755-candidato-11a` e `tcl_version_code=1096`. Use o artefato do build verificado acima enquanto estiver disponível.

```sh
gh workflow run pr-full-debug-build.yml --repo maurotrindade77/NuvioTV-Plus- \
   --ref tcl-signing-v2 -f tcl_signing_mode=publish \
   -f tcl_build_run=48058638051 \
   -f tcl_source_sha=932a83d46e085122baa77585f155c5faa33566f5 \
   -f tcl_unsigned_sha256=85d211e231f278272fcdea3b10194a22c52e00eff83a12d3d2375fdd58ea62da \
   -f tcl_candidate_tag=tcl-p755-candidato-11a -f tcl_version_code=1096
```
