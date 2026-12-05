# TCL P755 · Candidato 06 · Compatibilidade de reprodução

A branch `nuviotv-tv-p755` partiu de `9e0f79dd032e807dd213cf81fab2cd91ec566990`. A tag `tcl-p755-candidato-06` identifica a revisão compilada `c6f5c7e32dd4e3c8483a0d38bfec570525b0ddf8`. O Candidato 05 permanece publicado em `fc0779f4059e3193a3c671b4e1cd84299e7a916f`. O C06 é um FullRelease minificado e avulso, `versionCode` 1089, com pacote `com.nuvioplus.tv.tclp755`, nome **NuvioTV Plus TCL**, quatro ABIs e o certificado da versão anterior. [APK](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-06/NuvioTV-Plus-TCL-P755-Candidato-06.apk) · [Recibo](RECIBO-TCL-P755-Candidato-06.json)

## Base e incidente principal

A comparação usa o oficial histórico `7f7af4cceba72ceab845a8243942e445cfa807c6`, o fork pré-otimização `abfb1cfafd500401d94f3c8eb339e630475df6aa` e os APKs C04 e C05. O C04 estava 70 commits à frente do fork pré-otimização e nenhum atrás. A primeira integração customizada de DNS está em `5346edff4c53e56bba88328e78ee31cf2f31d284`. As mudanças A08 de origem e CloudStream vêm de `891d1e276` e `a89f75e4a`. [Oficial histórico](https://github.com/NuvioMedia/NuvioTV/commit/7f7af4cceba72ceab845a8243942e445cfa807c6) · [Comparação até o C04](https://github.com/maurotrindade77/NuvioTV-Plus-/compare/abfb1cfafd500401d94f3c8eb339e630475df6aa...b14818d018efc1ded520ff3a28ee692fd8dafd5d)

No C04, com **Sempre permitir** e DNS Cloudflare ativos, o canal BestCine parou após cerca de uma hora. A foto mostra bloqueio 307 de HTTPS para HTTP no primeiro salto daquela carga. O ensaio do C05 reproduziu em laboratório um cancelamento causado por tentativa inválida de trocar de fonte. A causa exata do 307 observado na TV segue sem confirmação. No C06 voltei a executar a cadeia que abre ALLOW salvo, associa a permissão à geração do player e mantém o contexto durante dez atualizações HLS com troca tardia de origem, áudio relativo, chave, Range e recuperação após 503. A mudança de origem não esgota um orçamento de sessão. O limite de saltos e a detecção de repetição pertencem a cada cadeia. [Evidências do C05](https://github.com/maurotrindade77/NuvioTV-Plus-/blob/9e0f79dd032e807dd213cf81fab2cd91ec566990/docs/optimization/tcl-p755/EVIDENCIAS-TCL-P755-Candidato-05.md)

## Matriz de caminhos

| Recurso | Entrada, motor e componente encontrado no APK | Política e diferença observada | Evidência executada |
| --- | --- | --- | --- |
| HTTP/HTTPS progressivo | URL de mídia → Media3/OkHttp com AARs locais; Range opcional | ALLOW por tentativa, TLS e headers de origem. O C06 limita Range a mídia HTTP(S) progressiva. | DataSource com 206/Range, TLS, autorização, revogação e fallback. TV pendente. |
| HLS e DASH | URI/MIME → `HlsMediaSource` local ou `DashMediaSource` 1.8.0 | A mesma permissão acompanha manifestos, segmentos e chaves HLS. Licenças DRM mantêm seus clientes. | HLS renovável com ALLOW em disco, parser e factory reais. DASH com MPD e recurso Range. Sem decodificação em Android. |
| SmoothStreaming | URI/MIME `application/vnd.ms-sstr+xml` → `DefaultMediaSourceFactory` → `SsMediaSource.Factory` 1.8.0 | O C06 conserva a fábrica adaptativa, evita a partição Range e usa o contexto HTTP da tentativa. | Regra de seleção antes/depois, classe refletida e método inspecionados no APK. Sessão SmoothStreaming pendente. |
| RTSP e RTSP sobre TCP | `rtsp:`/`rtspt:` → MediaItem → `RtspMediaSource.Factory` 1.8.0 | Credenciais ficam no URI para o autenticador nativo do protocolo. O esquema prevalece sobre uma indicação MIME genérica. | Normalização antes/depois, seleção pelo `Util` empacotado e bytecode de `RtspClient`. Sessão autenticada na TV pendente. |
| Arquivo e `content:` | `DefaultDataSource` local → `FileDataSource`/`ContentDataSource`; arquivo Blu-ray mantém clips e fábrica local. | Seleção de Range deixa os esquemas locais com o Media3. O envio externo conserva a permissão de leitura de `content:`. | Teste de seleção, código da intent e rotas conferidas no DEX. Sem leitura de provedor Android no ambiente. |
| Torrent direto | Magnet/arquivo torrent selecionado → `TorrentService`/`NuvioEngine` 0.1.7 → URL HTTP local | Trackers HTTP/UDP pertencem à engine. Uma URL reproduzível do Torrentio/TorBox continua preferida mesmo com infoHash. | Roteamento e testes da engine disponíveis na JVM; bibliotecas nativas preservadas. Torrent real na TCL pendente. |
| Usenet | NNTP por socket, TLS opcional, `libnuvio_usenet.so` e URL HTTP local com token | NNTP conserva autenticação e validação próprias. A ponte nativa fica fora de Range paralelo. | Testes de NNTP sintético, roteamento de engine e inspeção da biblioteca. Reprodução real pendente. |
| MPV | URL passada ao `NuvioMpvSurfaceView` → MPV Android 0.2.1, libmpv `fe753a782` e libavformat 63.20.101 | Motor usa pilha própria. O filtro A08 limita os headers enviados. TLS ativo como no oficial histórico. | AAR, símbolos e fontes examinados. Envio dos headers em execução Android e paridade de autenticação pendentes. |
| UDP de mídia | `udp:` pode chegar ao `UdpDataSource` Media3; protocolo de entrada também registrado no libavformat arm64/x86_64 | Fora do seguidor HTTP. Distinto dos trackers. | Presença no DEX e no registro nativo. Reprodução física não confirmada. |
| RTMP, RTMPS e FTP | O registro do libavformat arm64 e x86_64 inclui esses transportes de entrada. Media3 tenta carregar `RtmpDataSource` por reflexão e a extensão não consta no APK. | Paridade potencial via MPV, conforme a fonte e o motor selecionado. A presença nativa por si só não valida uma sessão. | Inspeção ELF, bytecode e DEX. Reprodução física não confirmada. |
| SRT e SMB | Entrada via engine não demonstrada. SRT e SMB não aparecem no registro de protocolos de entrada dos binários arm64/x86_64 inspecionados. | Não confirmado. | Inspeção ELF. |
| Player externo | `ACTION_VIEW`, URI e permissões Android onde aplicáveis | A aplicação externa escolhe seus protocolos e política de rede. | Código do launcher e declaração de intents. Sem execução em TV. |
| DNS, WebSocket, `nuvio:` e conta | DNS do cliente, mecanismos de comunicação e deep link | Caminhos auxiliares, fora do escopo da autorização de reprodução. | Regressões DNS e inspeção de manifesto/configuração pública. |

## Decisões por achado

- **Consulta de fontes em add-ons.** O bloqueio A08 dos dois sentidos era compartilhado por `/stream`, catálogo, meta, manifestos e outras operações. Separei a chamada Retrofit tipada de `/stream`; ela aceita a atualização HTTP → HTTPS nos três modos e só segue HTTPS → HTTP com ALLOW salvo no início da consulta e ainda vigente à hora do salto. A tag OkHttp leva a autorização daquela chamada. A consulta continua usando DNS, cliente validado e escopo de headers. Catálogo e meta mantêm a política anterior. O teste usa Retrofit real, alterna A → C → B → A, confere que os headers privados ficam na origem, alterna ASK/BLOCK e consulta catálogo separadamente. Permissão temporária de um filme fica com o player.
- **CloudStream.** O bloqueio A08 dos dois esquemas atingia `loadLinks` e o restante do cliente global em clones do NiceHttp. C06 identifica o trabalho estruturado de `loadLinks` pelo contexto de corrotina e usa um clone isolado do cache, com HTTP → HTTPS e TLS/hostname validados. Os testes verificam execução em outro dispatcher, `allowRedirects=false`, múltiplas origens, headers, hostname inválido e a política do cliente fora da resolução. Uma extensão opaca pode misturar autenticação e extração em `loadLinks`; distinguir cada consulta exige uma API de resolução explícita por requisição. A passagem HTTPS → HTTP continua bloqueada dentro desse cliente. O player e a consulta tipada do add-on continuam usando a política de reprodução aplicável.
- **RTSP.** A retirada de userinfo era herdada do oficial e do fork pré-otimização. O teste anterior perdia a credencial antes de entregar o URI ao player. No AAR 1.8.0, o `RtspClient` chama `parseUserInfo` na URI recebida e usa a cópia sem credenciais para as mensagens do protocolo. A normalização Basic fica restrita a HTTP/HTTPS no app. `rtsp`/`rtspt` mantém o formato de entrada. [Documentação Media3 RTSP](https://developer.android.com/media/media3/exoplayer/rtsp)
- **Conexões paralelas.** A condição herdada aceitava fontes locais e SmoothStreaming quando habilitada. O ramo construía um `OkHttpDataSource`, que não recebe `file:` nem `content:`. O C06 usa o esquema e a classificação do `Util` do AAR para decidir. O teste aprova HTTP progressivo e mantém HLS, DASH, SmoothStreaming, RTSP, UDP, arquivos, documentos e a ponte Usenet nos caminhos apropriados. O benchmark de reprodução física permanece pendente.
- **MPV e transporte validado.** A08 introduziu o filtro de headers do MPV e retirou caminhos históricos trust-all do app. O binário identifica `fe753a782`; a fonte correspondente concatena `http-header-fields` no dicionário global `headers` do libavformat. Falta um mecanismo de vinculação de credenciais à origem nessa integração. O filtro e `tls-verify` foram preservados. Certificados não confiáveis continuam fora da paridade com antigos caminhos trust-all. [Fonte do MPV](https://github.com/mpv-player/mpv/blob/fe753a782/stream/stream_lavf.c)

## Validação

| Verificação | Resultado |
| --- | --- |
| Antes da correção, com o predicado do C05 extraído sem mudar comportamento | Três casos dirigidos falharam como esperado. Perda de userinfo RTSP e seleção Range para local e SmoothStreaming. |
| FullDebug JVM | 3839 aprovados, 1 ignorado(s), zero falhas |
| FullRelease JVM dirigido | 261 aprovados, 0 ignorado(s), zero falhas |
| Instrumentação Android | APK de instrumentação empacotado com PlaybackHttpSettingsTest. Execução em Android pendente. |
| APK FullRelease minificado | Certificado, manifesto, quatro ABIs, ausência do atualizador, configuração pública de login e consultas TMDB conferidos. |
| R8 | Media3 reflexivo RTSP, SmoothStreaming, HLS e DASH, data sources locais, interfaces Retrofit e integração NiceHttp conferidos no DEX. As 112 bibliotecas nativas coincidem com C05. |
| Publicação | GitHub Actions reconstrói a transferência, verifica o hash e anexa o APK compilado e assinado localmente. |

As duas primeiras falhas de fixture do C06 exigiram completar o stub de `Uri.getPath` e usar uma base Retrofit terminada em barra. A primeira suíte integrada também revelou a ordem incorreta da preparação do cache VOD. A versão final identifica os formatos adaptativos antes de consultar o URI, com cobertura adicional de SmoothStreaming. A asserção de cache de metadados da tela inicial falhou naquela mesma rodada. Os resultados abaixo correspondem à nova execução da revisão compilada. A suíte consolidada ignora um teste que exige URL real de debrid. O Cloud estava sem uma TCL conectada, sem imagem de emulador e sem KVM. Os ensaios de laboratório e a inspeção do APK não executam as engines na TV. A investigação de sincronismo após avanços e retrocessos rápidos em Torrentio/TorBox permanece separada.

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:testFullDebugUnitTest
BUILD SUCCESSFUL in 2m 56s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:testFullReleaseUnitTest \
  --tests *PlaybackRedirectTest \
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
BUILD SUCCESSFUL in 2m 8s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:assembleFullRelease
BUILD SUCCESSFUL in 4m 29s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:assembleFullDebugAndroidTest
BUILD SUCCESSFUL in 16s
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

Atualize por cima do Candidato 05. Confira login, DNS Cloudflare e **Sempre permitir**. Deixe o mesmo canal ao vivo do BestCine tocar por pelo menos **75 minutos**, idealmente **90**. Depois abra brevemente um filme ou episódio BestCine, troque de episódio e confira o canal secundário e uma fonte Torrentio/TorBox. Se houver interrupção, foto da tela e tempo aproximado bastam para a investigação.
