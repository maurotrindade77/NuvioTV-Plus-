# TCL P755 · Candidato 05 · Autorização HTTP durante reprodução contínua

A branch `nuviotv-tv-p755` partiu de `2e2754dbd63cc2b3b1224505e96c1a01e7ec3ecf`. A tag `tcl-p755-candidato-05` identifica a revisão compilada `fc0779f4059e3193a3c671b4e1cd84299e7a916f`. Os commits posteriores registram a entrega. O APK tem o pacote `com.nuvioplus.tv.tclp755`, o nome **NuvioTV Plus TCL**, o certificado do Candidato 04 e `versionCode` 1088. [APK](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-05/NuvioTV-Plus-TCL-P755-Candidato-05.apk) · [Recibo](RECIBO-TCL-P755-Candidato-05.json)

## Ocorrência na TV e resultado da investigação

Com **Sempre permitir** salvo, DNS Cloudflare ativo e as demais configurações padrão, o canal ao vivo do BestCine começou a tocar e falhou após cerca de 60 minutos. A foto registra HTTP 307 com `Location` presente, HTTPS → HTTP, troca de origem e zero saltos seguidos naquela requisição. A origem pode mudar só pelo esquema ou porta. O relógio aproximado indica quando a falha apareceu. O formato, o estágio da carga, as URLs, a cadeia posterior e a identidade da fábrica usada na TV permanecem desconhecidos.

A leitura do C04 confirmou que a troca de origem por si só é admitida e que o seguidor usa o limite e a detecção de ciclos por requisição. O grant depende da geração e da política salva e carece de um temporizador de sessão. A atualização de link por expiração tem regras próprias de status e pistas de credencial e não explica, por evidência disponível, o 307. As fábricas adaptativas já tinham cobertura parcial de atualização de playlist no C04. O caso antigo usava um grant avulso e duas cargas manuais.

## Defeito reproduzido e correção

A preparação de uma nova fonte ou episódio revogava o grant atual no começo da seleção. Se a nova opção fosse inválida ou sua resolução falhasse, o Media3 ainda usava a fábrica da transmissão original com as chamadas canceladas. Rodei o teste `a rejected source or episode selection leaves the current live transport authorized` na base do C04. Depois de seis cargas HTTPS bem-sucedidas, as duas seleções inválidas mantiveram a fonte original, porém a carga tardia falhou com `HttpDataSourceException` causada por `IOException: Canceled`. O mesmo teste passa no C05. A reprodução controlada demonstra esse defeito de ciclo de vida. A causa exata do DOWNGRADE exibido na TCL segue em aberto, pois o relato não confirma uma tentativa de troca de fonte e o erro reproduzido no C04 foi de cancelamento.

O C05 revoga o grant quando a substituição é confirmada. O cliente, os DataSources, o wrapper HLS, as cargas adaptativas e a reconstrução para legendas recebem o contexto explícito de uma tentativa. O recarregamento na mesma fonte confere o vínculo com a instância Media3 atual. Recuperações pendentes verificam a geração para deixar a próxima fonte intacta. Ao detectar um bloqueio HTTP de uma fábrica atual enquanto o modo salvo é **Sempre permitir**, o player pode reconstruir o contexto uma única vez por fonte. Uma segunda incoerência produz diagnóstico terminal. Essa recuperação mantém a intenção de pausa e a posição aplicável. Em modo ao vivo, o Media3 usa a posição padrão da janela. As renovações normais e as trocas de CDN usam a mesma fábrica sem reiniciar o player. ASK e BLOCK continuam retirando a autorização conforme a preferência salva.

A tela de falha pode mostrar modo ativo e capturado, geração, transporte e estado do permit. O novo texto distingue uma incoerência interna em **Sempre permitir** de um bloqueio escolhido em **Bloquear** ou de uma confirmação em **Perguntar**. O diagnóstico inclui esquemas, status e saltos. Os logs alterados do wrapper HLS e da autorização registram a categoria da falha sem endereços, query strings, credenciais ou headers privados. A validação TLS, as regras de método, os limites por cadeia e o isolamento de credenciais por origem continuam em vigor. Os clientes de DNS, conta, add-ons, TMDB e DRM e as engines externas conservam suas rotas. O diagnóstico de seek do C04 permanece disponível. A causa do descompasso relatado no Torrentio com TorBox ainda está em investigação.

## Evidências executadas

| Verificação | Resultado |
| --- | --- |
| Reprodução controlada na base C04, FullDebug JVM | Uma falha esperada de cancelamento após seleção inválida |
| FullDebug consolidado no C05 | 3833 aprovados, 1 ignorado(s), zero falhas |
| FullRelease dirigido JVM | 179 aprovados, 0 ignorado(s), zero falhas |
| DataSource e transporte | 20 testes controlados |
| Instrumentação Android | APK de instrumentação empacotado com PlaybackHttpSettingsTest. Execução em Android pendente. |
| FullRelease minificado | Manifesto, assinatura anterior, quatro ABIs, R8, Baseline Profile e ausência do atualizador conferidos |
| Configuração pública | Configuração de login de referência conferida e consultas TMDB de amostra aprovadas |
| BestCine na TCL | Reteste físico contínuo pendente |

A fixture principal reabriu o DataStore persistido em ALLOW e usou a mesma fábrica adaptativa e o wrapper HLS usados pelo Media3 no app. Após cinco atualizações apenas HTTPS, a fixture introduziu 307 tardios. Foram dez atualizações no total, com áudio alternativo relativo, mudanças A → C → B → A, retorno a origem anterior em novas requisições, chaves, `Range`/206, URL assinada e recuperação de um HTTP 503 por uma nova tentativa da carga no teste. Alterar outra chave do DataStore conservou o modo e a identidade do grant. A validação observou a URI efetiva e os headers em cada servidor, incluindo o retorno à origem que originalmente forneceu os headers privados. O parser HLS é o da dependência real. As cargas foram acionadas pelo teste JVM através do DataSource. O Cloud não tinha um dispositivo nem emulador Android para rodar o tracker Media3 completo ou decodificar vídeo.

A inspeção de bytecode do AAR HLS com `javap -private -c` confirmou que `DefaultHlsPlaylistTracker`, `MediaPlaylistBundle` e `HlsChunkSource` chamam `HlsDataSourceFactory.createDataSource` para manifesto, renovação, segmento e chave. `DefaultHlsDataSourceFactory` delega à `DataSource.Factory` fornecida pelo aplicativo. Para playlists ao vivo, `HlsParameterSetInitDataSource` preserva a URI efetiva e repassa a playlist. Sua sondagem de SPS/PPS vale para listas finalizadas elegíveis.

O teste de recuperação simulou de forma explícita a ausência de grant em uma fábrica identificada como ALLOW. Conferiu os dados sanitizados, a reserva de somente uma recuperação e o 307 aceito pela fábrica reconstruída. Os casos que já existiam cobriram revogação para ASK/BLOCK durante carga, cliques atrasados, TLS e hostname inválidos, Location incorreto, métodos, limite de saltos, ciclo real, HLS, DASH e os caminhos de DNS. A suíte consolidada ignora um teste dependente de URL real de debrid. O APK confirmou que as 112 bibliotecas nativas coincidem com o Candidato 04 e que os cinco membros Media3 acessados por reflexão continuam presentes. O GitHub Actions reconstrói, verifica e anexa o arquivo assinado localmente.

### Comandos da revisão entregue

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:testFullDebugUnitTest
BUILD SUCCESSFUL in 2m 48s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:testFullReleaseUnitTest \
  --tests *PlaybackRedirectTest \
  --tests *PlaybackHttpConsentTest \
  --tests *PlaybackHttpModePreferenceTest \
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
BUILD SUCCESSFUL in 3m 10s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:assembleFullRelease
BUILD SUCCESSFUL in 8m 58s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:assembleFullDebugAndroidTest
BUILD SUCCESSFUL in 28s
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

## Reteste físico prioritário

1. Instale por cima do Candidato 04, sem desinstalar. Confira login, DNS Cloudflare e **Sempre permitir**.
2. Abra o mesmo canal BestCine e deixe tocar por pelo menos 75 minutos, idealmente 90. Confira imagem e som no início e se houve nova pergunta, reinício, interrupção ou descompasso.
3. Se falhar, anote o tempo aproximado e fotografe o diagnóstico. Depois confira brevemente filme ou episódio BestCine, troca de episódio, canal secundário e Torrentio com TorBox.
