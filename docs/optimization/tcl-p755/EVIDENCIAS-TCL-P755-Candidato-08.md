# NuvioTV Plus TCL P755 · Candidato 08

A branch `nuviotv-tv-p755` partiu de `2734febffdfc3a8a33f804cedbaa55617b9231ec`, o commit documental posterior ao C07 compilado em `6712857c614ee663afadf2bfafec404d75e3a766`. A tag `tcl-p755-candidato-08` identifica a revisão `db1498f3374ce982ddf23aa212c438fe13031ede`. O FullRelease universal é um APK avulso, com pacote `com.nuvioplus.tv.tclp755`, `versionCode` 1091, quatro ABIs e o certificado da edição TCL. [APK](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-08/NuvioTV-Plus-TCL-P755-Candidato-08.apk) · [Recibo](RECIBO-TCL-P755-Candidato-08.json)

## Evidência e decisões

| Frente | Evidência anterior | Alteração e prova | Limite |
| --- | --- | --- | --- |
| Atualização de `/stream` | Com a sessão em memória recriada, o cache do OkHttp voltou a servir A. O teste C07 esperava B e recebeu A. A resposta antiga era 200, não um 404 armazenado. | `forceRefresh` passa do repositório pelo Retrofit e chega ao OkHttp como `max-age=0`. O teste confirma cache frio, hit normal, 200 renovado, `If-None-Match` e 304 que mantém a URL. O cache escolhe o validador para cada destino mesmo com redirecionamento. | Um 304 ou URL igual não demonstram reparo; a recuperação termina sem reabrir automaticamente a mesma URL. |
| HTTP 404 após início | O C07 exigia indício de expiração no URL após o primeiro frame. O proprietário observou o 404 por volta de 30 s em uma sessão posterior à que durou 93 minutos. A foto não identifica qual recurso falhou. | A política do Loader registra o tipo da carga pelo próprio objeto de erro. Erro no link inicial ou manifesto elegível pode renovar exclusivamente o add-on instalado associado à fonte. O link rejeitado deixa de ser reutilizado na pesquisa daquele conteúdo, perfil e política. A fixture usa Retrofit, cache HTTP, HLS e o cliente Media3 para reproduzir dois incidentes de playlist, atualizar A → B → C e voltar à fonte recém-resolvida na mesma execução. O erro distingue manifesto, segmento, chave ou causa indeterminada. | Um segmento continua com a recuperação de rendition do Media3. Uma fonte ambígua ou sem correspondência termina com diagnóstico e ação manual. A causa física do 404 permanece indeterminada. |
| Trabalho concorrente e nova tentativa | Buscas normais já eram compartilhadas e o fluxo HLS saudável faz operações distintas em paralelo. A orientação sobre limite do provedor é uma hipótese. | A renovação tem prazo de 12 s e uma tentativa automática por incidente. Uma troca de URL, fábrica ou instância mantém o orçamento. A tela aceita uma nova tentativa manual, respeita Retry-After de 429/503 e o botão Voltar cancela a operação pendente. Em teste, trocar a política cancela o transporte da chamada anterior. Uma busca forçada substitui a pesquisa normal obsoleta e mantém os consumidores ativos ligados à mesma atualização. | Instância antiga, fonte e episódio são protegidos pela geração. O orçamento volta após cinco segundos estáveis no mesmo player ativo e pelo menos dois segundos de avanço real sem seek. |
| DNS na retomada | O relógio de `System.nanoTime()` não engloba a suspensão profunda no Android. O cache podia seguir em memória com TTL aparentemente válido ao acordar. | O resolvedor e a sessão usam `SystemClock.elapsedRealtime()` para cache, cooldown, diagnóstico e prazos. Em JVM, relógio controlado exercitou TTL positivo, negativo e parcial, cooldown e rotas alternativas. A suíte existente inclui filas, troca de rede e geração obsoleta. A expiração usa tempo decorrido e independe da hora civil. | A validação demonstra a passagem do tempo lógico; o processo só reavalia a condição quando volta a executar. |
| Reconhecimento DASH | URL opaca e tipo genérico podem exigir a sondagem já existente. O C07 terminava a inspeção antes de instruções de processamento válidas no preâmbulo XML. | O detector aceita comentários, instruções de processamento e DOCTYPE inerte antes da raiz `MPD`, com 512 bytes de limite. A fixture usa o DashManifestParser resolvido pelo build, o XMLPull de teste e leitura em fragmentos. A fixture fornece o par de retorno do Android, ausente no stub JVM. | O scanner lê somente o prefixo: não busca entidades externas nem muda URIs, segmentos, MIME explícito ou a seleção normal de fábrica. |
| Idioma e qualidade | A seleção manual anterior filtrava por add-on. Add-ons comuns frequentemente deixam `Stream.quality` vazio e trazem informações no nome, descrição ou arquivo. | As fileiras locais combinam add-on, idioma e qualidade antes de paginar, com totais cruzados. O classificador prioriza resolução e idiomas estruturados, usa rótulos explícitos e conserva fontes sem informação. As publicações de resultado, badges, debrid e Usenet passam pela mesma projeção da seleção vigente. | A interface informa o que a fonte declara. Dublado, Legendado e Dual áudio não confirmam faixas reais. O Cloud estava sem dispositivo e sem emulador e a tela ainda precisa de revisão visual e navegação com o controle na TCL. |

## Contagens do cenário controlado

- Cache normal e renovação da mesma consulta `/stream`: três trocas HTTP no total para consulta fria, cache quente, atualização 200 e revalidação 304. O hit normal não abriu conexão. No C07, o teste falhou já na atualização 200, que retornou A do cache.
- Dois incidentes na mesma sessão de teste: três consultas à origem do add-on, três ao destino final de resolução, uma a outro add-on (busca inicial) e quatro cargas de playlist, para 11 trocas. O servidor recebeu a indicação de revalidação nos quatro saltos das duas renovações. A instrumentação da fixture registrou pico de duas trocas simultâneas até os cabeçalhos e zero ativas ao final. A reabertura da busca após cada troca reutilizou o JSON recém-validado. Essa fixture isola o manifesto; segmentos e chaves são cobertos pelas regressões do C07.
- O teste de troca de política identificou o cancelamento da chamada antiga no OkHttp. As duas respostas 429/503 de teste causaram uma requisição cada, com o prazo informado pelo servidor.
- Após a busca de controle, alternar as projeções de idioma e qualidade gerou zero pedidos adicionais. A busca e a preparação de fontes usam as mesmas entradas, sem filtro visual no autoplay ou nas alternativas do Usenet.

## Preservação e limites

Continuam valendo `Sempre permitir`, o escopo da autorização pelas gerações C05–C07, as transições entre origens e a validação TLS. As regressões incluem HLS com BOM e áudio independente, chaves AES, leituras fragmentadas, URIs relativas pela origem final, rotas DNS A/AAAA e RTSP/SmoothStreaming/arquivos. A reprodução HLS saudável usa os carregamentos do Media3 sem nova sondagem preventiva. O C08 mantém o tamanho de buffer, decodificadores, tunelamento, paralelismo e a preferência de reaproveitar o último link. A quantidade de chamadas suportada pelo serviço BestCine na TV segue desconhecida. A limitação de uma conexão do BestCine-TV depende de regras Xtream e não foi aplicada ao NuvioTV. [Referência BestCine-TV](https://github.com/BestCine/BestCine-TV/tree/34325a79011469a390cd4fabec0f864372b1851c)

O filtro fica no seletor antes da reprodução. A seleção é mantida na mesma tela e ao voltar do player. As opções têm foco distinto de seleção e a primeira fonte aponta para a fileira de qualidade. A busca automática e os caminhos de reprodução durante o player continuam utilizando as listas elegíveis anteriores à projeção visual. A classificação usa informações já recebidas e não inspeciona as faixas reais dos arquivos.

## Gates e distribuição

| Gate | Resultado |
| --- | --- |
| JVM FullDebug | 3862 aprovados, 1 ignorado(s), zero falhas |
| JVM FullRelease dirigido | 288 aprovados, 0 ignorado(s), zero falhas |
| FullRelease minificado | Identidade, hash, versão embutida, assinatura, quatro ABIs, recursos e ausência do atualizador confirmados no APK. |
| Instrumentação | APK de instrumentação empacotado com PlaybackHttpSettingsTest. Execução em Android pendente. |
| Componentes | As 112 bibliotecas nativas coincidem com o C07. As classes refletidas do Media3, assinaturas JNI, Retrofit e a integração HLS foram inspecionadas no DEX. |
| Login e TMDB | Configuração pública do backend e consultas de filmes, séries, provedores brasileiros e IDs externos conferidas. |
| GitHub | Actions verificou a transferência e anexou o APK compilado e assinado no Cloud. |

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:testFullDebugUnitTest
BUILD SUCCESSFUL in 3m 20s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:testFullReleaseUnitTest \
  --tests *PlaybackRedirectTest \
  --tests *ManifestPrefixDashTest \
  --tests *ManualStreamFiltersTest \
  --tests *PlaybackSourceRenewalTest \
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
BUILD SUCCESSFUL in 3m 35s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:assembleFullRelease
BUILD SUCCESSFUL in 7m 20s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:assembleFullDebugAndroidTest
BUILD SUCCESSFUL in 32s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:dependencyInsight \
  --configuration fullDebugUnitTestRuntimeClasspath \
  --dependency com.squareup.okhttp3:okhttp
BUILD SUCCESSFUL in 2s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:dependencyInsight \
  --configuration fullReleaseRuntimeClasspath \
  --dependency com.squareup.okhttp3:okhttp
BUILD SUCCESSFUL in 2s
```

## Reteste na TCL

Instale por cima da edição já instalada. Confira login, DNS e **Sempre permitir**. Abra e saia do canal afetado algumas vezes, incluindo após vídeo gravado, e observe os primeiros 1–2 minutos. Teste os filtros e uma troca de episódio. Faça uma sessão contínua de 75–90 minutos e confira brevemente o canal secundário e Torrentio/TorBox. Em caso de falha, a ação, o tempo aproximado e uma foto bastam. Os testes JVM e a inspeção binária não reproduzem vídeo na TCL. O sincronismo após avanços e retrocessos rápidos continua em investigação separada.
