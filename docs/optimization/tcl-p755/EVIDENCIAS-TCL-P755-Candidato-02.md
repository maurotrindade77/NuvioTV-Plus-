# TCL P755 · Candidato 02 · HTTP 307

O Candidato 01 devolveu ao Media3 uma resposta 307 HTTP→HTTPS em uma cadeia sintética. O teste de regressão falhou com `HttpDataSource.InvalidResponseCodeException` e código 307 antes da mudança. A mesma factory de produção passou a ler bytes 206 no destino após a correção. O teste usa o AAR modificado `lib-datasource-okhttp-release.aar` já versionado pelo projeto.

Na TCL, o proprietário confirmou login no Candidato 01, falha do BestCine em filmes, séries e canais e reprodução normal no oficial. Também relatou que Torrentio com TorBox e um canal secundário funcionavam no Candidato 01. A captura mostra o erro emitido pelo Media3. Ela deixa em aberto a direção do salto real, o tipo de mídia, o destino e seus requisitos de credenciais. A cadeia do BestCine e a reprodução VIP ainda precisam de confirmação na TCL. [Código do Candidato 01](https://github.com/maurotrindade77/NuvioTV-Plus-/tree/f77ed73837dfd42426a5ecc044061e5e1e86181d)

## Rota e correção

- O catálogo recebe `StreamResponseDto` pelo cliente de add-ons. O mapeamento preserva `url` e `behaviorHints.proxyHeaders`. Ao selecionar uma fonte HTTP, o controlador higieniza os headers e passa a URL ao player. `PlayerMediaSourceFactory` escolhe a rota pelo MIME ou sinais da fonte. HLS e DASH usam a factory adaptativa. O progressivo pode passar pelo cache de disco ou pela leitura paralela por Range. A factory HTTP e o caminho paralelo agora usam a política comum de redirecionamento. A URI efetiva continua disponível à resolução relativa de segmentos.
- `followSslRedirects(false)` no Candidato 01 impedia qualquer mudança de esquema. No cliente de mídia, redirecionamentos permitidos são seguidos na mesma chamada OkHttp, com TLS e hostname validados. A prevenção de HTTPS→HTTP vale para qualquer salto. O limite é de oito saltos seguidos e revisitas de URL e método são detectadas. HTTP 307/308 preservam o método. Reenvios de corpos para outra origem são recusados.
- Origem inclui esquema, host e porta. Cookies, `Authorization`, `Referer` e headers específicos ficam na origem. A leitura parcial conserva `Range` e a negociação necessária. Uma URL assinada fornecida em `Location` é usada diretamente pela requisição, protegida pelo TLS quando o destino é HTTPS. A retomada guarda a URL de entrada se reutilizar seus headers na URL resolvida mudaria a origem.
- O erro determinístico chega tipado ao Media3. A política de carga e o controlador encerram as tentativas da mesma fonte e o player mostra fase HTTP, status, presença de `Location`, mudança de esquema e origem, saltos e motivo. O texto do diagnóstico e o registro HTTP omitem URLs, caminhos, queries e valores de headers. A recuperação de timeout transitório continua disponível. `RedirectReportingDataSource` só informa o destino após abertura bem-sucedida.
- O caso observado não identifica uma extensão CloudStream nem o MPV. A política específica do cliente gerenciado CloudStream continua com o contrato A08 de bloquear mudanças de esquema. Os testes do wrapper real e de legendas passaram. DNS, configuração da conta, updater manual, parâmetros de buffer, imagem e áudio conservaram suas políticas de configuração.

## Testes na revisão `53789e4eef5562f19256b45eb1088c7e67c59bef`

| Execução | Resultado |
| --- | --- |
| Regressão antes da alteração da política | Um teste falhou com HTTP 307, conforme esperado |
| FullDebug consolidado | 3815 aprovados, 1 ignorado(s), 0 falhas |
| FullRelease dirigido | 133 aprovados, 0 ignorado(s), 0 falhas |
| FullRelease minificado | Build e verificação de assinatura concluídos |
| Android físico e login autenticado do Candidato 02 | Pendentes |

O teste ignorado na suíte consolidada é o teste de frame rate que usa uma URL real de debrid. A suíte cresceu com os 10 casos dirigidos de redirecionamento. No preparo da reprodução, ajustei o mock de `Uri` e o DNS da fixture de hostname para testar os caminhos HTTP e TLS pretendidos. O HLS foi validado pelo parser de playlist da dependência em uso. O segmento sintético MPEG-TS contém H.264 e AAC e os testes conferiram os bytes transportados. A JVM não reproduziu ou decodificou o vídeo. OkHttp resolveu `5.3.2` na JVM e no FullRelease por meio do NiceHttp 0.4.17. A versão 4.12.0 declarada no catálogo também passou nos dez casos de redirecionamento em uma verificação adicional de compatibilidade no host. Os SHAs dos AARs constam no recibo.

### Casos dirigidos novos

- a remembered link never gives its entry credentials to a redirected origin
- missing invalid and cyclic redirects stop without a load retry
- production data source reads byte range after a 307 upgrade
- redirected bad certificate and bad hostname are both refused
- live HLS playlist uses its redirected URI and its segment follows HTTPS 308
- redirect limit is independent of the server choosing a new URL at each step
- cancel interrupts a request waiting at the redirected destination
- upgrade then TLS hop never sends a final downgrade request
- 308 retains method and private headers at the same TLS origin
- transient network errors are still retryable

### Comandos e estado

Para reproduzir a falha inicial com a política do Candidato 01 e a fixture desta etapa, usei `./gradlew --offline :app:testFullDebugUnitTest --tests '*PlaybackRedirectTest'` com um caso ativo de HTTP 307 e o ajuste de teste para usar a confiança TLS da fixture. As execuções a seguir partiram da revisão compilada.

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:testFullDebugUnitTest
BUILD SUCCESSFUL in 2m 38s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:testFullReleaseUnitTest \
  --tests *PlaybackRedirectTest \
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
BUILD SUCCESSFUL in 3m 5s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:assembleFullRelease
BUILD SUCCESSFUL in 11m 22s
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
BUILD SUCCESSFUL in 1s
```

O APK foi produzido com a chave existente da TCL e `CI_USE_DEBUG_SIGNING=false`. O APK confirma `com.nuvioplus.tv.tclp755`, `versionCode` 1085, `versionName` `1.2.0-beta.4-tcl-c02`, quatro ABIs e certificado idêntico ao Candidato 01. O manifesto, os símbolos JNI, os cinco membros privados Media3, a política de redirecionamento após R8, o CA bundle e o cliente gerenciado CloudStream foram inspecionados. O R8 distribuiu classes do Startup Profile por dois DEXs, com o Baseline Profile empacotado. As 112 bibliotecas nativas coincidem byte a byte com o Candidato 01. A configuração pública de login corresponde ao controle e o endpoint público respondeu HTTP 200. As consultas públicas TMDB retornaram catálogos e IDs externos usados por add-ons.

O commit deste relatório é posterior à compilação. A tag do lançamento aponta para o commit compilado. O recibo informa tamanho e SHA-256 do APK. [Semântica de HTTP 307 e 308](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.4.8) · [Códigos de erro do Media3](https://developer.android.com/reference/androidx/media3/common/PlaybackException#ERROR_CODE_IO_BAD_HTTP_STATUS())

## Ensaio na TCL

Instale o APK sobre o Candidato 01 e abra **NuvioTV Plus TCL**. Confira que a conta e as preferências permaneceram. Abra um filme, um episódio e um canal do BestCine. Confirme imagem e som no início. Confira Torrentio com TorBox e o canal secundário que já funcionava. Se uma fonte falhar, uma foto da mensagem e dos detalhes na tela é suficiente para a próxima análise.
