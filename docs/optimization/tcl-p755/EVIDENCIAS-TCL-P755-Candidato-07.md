# NuvioTV Plus TCL P755 · Candidato 07

O C07 parte do HEAD `42842fda3` da branch `nuviotv-tv-p755` e preserva a distribuição C06 (`c6f5c7e32dd4e3c8483a0d38bfec570525b0ddf8`). A tag `tcl-p755-candidato-07` aponta para o commit compilado `6712857c614ee663afadf2bfafec404d75e3a766`. O APK FullRelease tem código `1090`, pacote `com.nuvioplus.tv.tclp755` e o mesmo certificado do C06. [Download direto](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-07/NuvioTV-Plus-TCL-P755-Candidato-07.apk) · [Recibo](RECIBO-TCL-P755-Candidato-07.json) · [Evidências do C06](https://github.com/maurotrindade77/NuvioTV-Plus-/blob/42842fda3902358e285865290ee602d0f8e64838/docs/optimization/tcl-p755/EVIDENCIAS-TCL-P755-Candidato-06.md)

## Achados e decisões

| Achado | Evidência antes | Decisão no C07 | Validação executada | Limite |
| --- | --- | --- | --- | --- |
| Sondagem de HLS | A primeira leitura parcial de uma resposta .txt com BOM devolveu MIME nulo. O caminho chamado HEAD também era implementado como GET. O parser do AAR rejeitou o manifesto UTF-8 com BOM recebido sem tratamento. | HEAD real com até 2 s e GET Range no tempo restante de 8 s. A leitura acumula no máximo 512 bytes e termina com evidência suficiente, corpo concluído, cancelamento ou prazo. A fábrica HLS entrega o cabeçalho normalizado ao parser. A sondagem só entra na recuperação elegível. | MockWebServer com fragmentação UTF-8, EOF incompleto, HTML, JSON, resposta vazia, DASH e cancelamento da conexão. TLS real da fixture, redirect a outra origem, extensão ausente e parâmetros assinados preservados. ParsingLoadable e HlsPlaylistParser do AAR usaram a URI final para a referência relativa. Chave AES de 16 bytes em resposta fragmentada ficou íntegra. | Sessão física pendente. O 307 observado na TV é de outra categoria. |
| Cache da busca de fontes | Em ASK, um /stream que exige downgrade falhou e outro add-on produziu um resultado parcial. Após salvar ALLOW, o peek ainda devolvia aquele resultado. | A identidade da busca inclui a instância da política salva usada nas solicitações /stream. O cache observa a vigência, cancela o produtor obsoleto e reinscreve observadores ativos na geração atual. Buscas sem /stream, incluindo a continuação de plugin, conservam sua identidade. | Teste com Retrofit real, dois add-ons e TLS, reabertura antes do TTL e verificação de peek. Teste concorrente com barreiras confirma cancelamento do ALLOW antigo, passagem por BLOCK e uma nova busca ALLOW compartilhada, mesmo com resposta antiga atrasada. | O TTL e os limites originais continuam em vigor. O cache atua na busca da lista de fontes. |
| Janela ao vivo | O ExoPlayer empacotado traduz BehindLiveWindowException para o erro fatal 1002. O C06 encaminhava esse código à sondagem de formato. O tracker HLS também produz PlaylistResetException em uma regressão de sequência. | Recupera 1002 e reset tipado de HLS ao vivo na mesma instância via seekToDefaultPosition e prepare. A sessão conserva a fonte, a fábrica HTTP, os controles de faixa, a superfície, o volume e o estado de pausa do usuário. Há até duas tentativas em 60 s, com watchdog de 30 s, suficiente para cobrir uma conexão e leitura normais configuradas em 15 s cada. Nova falha enquanto prepara ou esgotamento produz erro localizado. | O teste da integração de recuperação monitora as chamadas no player, pausa, READY, esgotamento, timeout, sessão substituída, política revogada e callback tardio. A classe e as chamadas de recuperação constam no APK minificado. | Decodificação e continuidade na TCL pendentes. Erros de TLS, 401/403, redirects e VOD sem evidência de janela não são candidatos à recuperação específica. |
| Manifesto estagnado | O tracker empacotado atualiza playlists e detecta regressão e ausência de avanço em função da duração-alvo. O estudo do BestCine contém revalidação auxiliar. | A ausência de um caso reproduzido que exija uma consulta adicional mantém a atualização de playlists a cargo do tracker existente. | Inspeção do AAR e testes de renovação HLS, erro transitório e troca tardia de origem do C06, reexecutados. | Um cenário físico com playlist estagnada ainda pode fundamentar nova investigação. |

## Escopo preservado e referência comparativa

**Sempre permitir** continua ligado ao valor salvo `media_http_mode` e ao contexto da reprodução válida. A suíte reexecutou mudanças HTTP ↔ HTTPS, retornos a origens anteriores, redirects relativos, rotas tardias de HLS, áudio, chave, Range, revogação e rejeição de fonte inválida. Os limites de saltos continuam por requisição. A fábrica do Media3 usa a URI final como base do manifesto e a entrada original com sua query assinada ao abrir a fonte de novo. A autenticação mantém o escopo por destino. A continuidade do contexto local tem prazo distinto da validade de qualquer token do serviço.

A compilação conserva DNS Cloudflare e os caminhos A/AAAA, RTSP/rtspt, conteúdo local, SmoothStreaming, Range progressivo, torrent/Usenet, MPV e player externo. As 112 bibliotecas nativas coincidem byte a byte com o C06. O APK manteve os factories Media3 acessados por reflexão e os métodos JNI e de controle de memória inspecionados, além dos perfis ART. O atualizador interno segue ausente. A verificação de backend confirmou a URL e a chave pública aprovadas. As consultas TMDB de filmes, séries, provedores brasileiros e IDs externos responderam.

O CloudStream aceita HTTP → HTTPS no contexto loadLinks e bloqueia HTTPS → HTTP nesse cliente. O MPV usa a própria pilha e conserva o filtro de cabeçalhos privados. O estudo comparou o fallback HLS e a recuperação ao vivo do BestCine-TV com a detecção de prefixo do Desktop. O código do C07 usa as interfaces já existentes no Nuvio e no Media3. Os dois repositórios de referência incluem a licença GPLv3 e foram usados como referência de comportamento. [BestCine-TV 34325a790](https://github.com/BestCine/BestCine-TV/tree/34325a79011469a390cd4fabec0f864372b1851c) · [BestCine Desktop 445fa86ca](https://github.com/BestCine/BestCine/tree/445fa86ca8c8b302cfd689d1b797e8bb5f8115ed)

## Testes, APK e distribuição

| Gate | Resultado |
| --- | --- |
| JVM FullDebug consolidado | 3849 aprovados, 1 ignorado(s), zero falhas |
| JVM FullRelease dirigido | 275 aprovados, 0 ignorado(s), zero falhas |
| Instrumentação | APK de instrumentação empacotado com PlaybackHttpSettingsTest. Execução em Android pendente. |
| Build | FullRelease minificado, com resource shrinking e quatro ABIs. Hash, assinatura, identificação e revisão embutida conferidos. |
| GitHub Actions | Verifica a transferência, a revisão e o SHA-256 e anexa o APK compilado e assinado no Cloud. |

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:testFullDebugUnitTest
BUILD SUCCESSFUL in 3m 15s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:testFullReleaseUnitTest \
  --tests *PlaybackRedirectTest \
  --tests *LiveWindowPlaybackRecoveryTest \
  --tests *StreamSearchSessionCacheTest \
  --tests *PlaybackHttpConsentTest \
  --tests *PlaybackHttpModePreferenceTest \
  --tests *PlayerMediaSourceFactoryTest \
  --tests *VodCachePreparationTest \
  --tests *StreamRepositoryPluginIsolationTest \
  --tests *PlayerStreamTypeTest \
  --tests *TorrentMagnetTest \
  --tests *NntpProvider* \
  --tests *UsenetEngineUrls* \
  --tests *HlsParameterSetInitTest \
  --tests *CachedSourceRefreshCandidateTest \
  --tests *DeviceLocalPlayerPreferencesTest \
  --tests *RelativeSeekTargetTest \
  --tests *PlayerScrubRatesTest \
  --tests *RedirectReportingDataSourceTest \
  --tests *MediaOriginPolicyTest \
  --tests *SubtitleCredentialScopeTest \
  --tests *SubtitleRoutingTest \
  --tests *ManagedCloudstreamHttpTest \
  --tests *PlaybackFallbackCallsTest \
  --tests *PlaybackNetworkingSslVerificationTest \
  --tests *ProxyHeadersProtocolTest \
  --tests *ParallelRangeChunkLeaseTest \
  --tests *ParallelRangeByteBufferReadTest \
  --tests *CloudflareDns* \
  --tests *Http1OnlyTest \
  --tests *NoDelaySocketFactoryTest \
  --tests *ServerDiscoveryPolicyTest \
  --tests *MemberAccessRepositoryTest \
  --tests *LegacyAppUpdateCleanupTest \
  --tests *ImagePreferenceWriteTest \
  --tests *BitrateAwareLoadControlTest \
  --tests *GitHubContributorsRepositoryTest \
  --tests *CollectionTransferFilesTest
BUILD SUCCESSFUL in 2m 27s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:assembleFullRelease
BUILD SUCCESSFUL in 5m 19s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:assembleFullDebugAndroidTest
BUILD SUCCESSFUL in 18s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:dependencyInsight \
  --configuration fullDebugUnitTestRuntimeClasspath \
  --dependency com.squareup.okhttp3:okhttp
BUILD SUCCESSFUL in 1s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:dependencyInsight \
  --configuration fullReleaseRuntimeClasspath \
  --dependency com.squareup.okhttp3:okhttp
BUILD SUCCESSFUL in 1s
```

## Reteste na TCL

Atualize a edição TCL por cima da instalada. Confira login, DNS Cloudflare e **Sempre permitir**. Use o mesmo canal BestCine por 75–90 minutos e depois confira brevemente um filme ou episódio, troca de episódio, o canal secundário e Torrentio/TorBox. Caso haja falha, informe a ação, o tempo aproximado e envie uma foto da tela.

A causa exata do 307 após cerca de uma hora com ALLOW ativo ainda precisa de confirmação na TV. Os testes de JVM e a inspeção de APK foram feitos sem uma TCL ou emulador disponível. O sincronismo após avanços e retrocessos rápidos no Torrentio/TorBox continua em investigação própria.
