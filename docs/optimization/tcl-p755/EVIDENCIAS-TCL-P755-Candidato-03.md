# TCL P755 · Candidato 03 · BestCine e seek

## O que a TCL confirmou no Candidato 02

A instalação manteve o login, as configurações e o DNS Cloudflare. O BestCine ao vivo passou em 5 e 20 minutos. O canal secundário passou em 5 minutos. Navegação, pesquisa, capas, pausa e retomada também funcionaram. A foto de uma falha registra uma requisição de mídia que recebeu HTTP 307 com `Location` de HTTPS para HTTP. O player bloqueou o primeiro salto dessa requisição. Uma troca de esquema já muda a origem. A foto deixa em aberto o domínio de destino e a cadeia posterior. O relato registra a falha em dois caminhos do BestCine VIP, ao trocar episódio dentro do player e ao abrir um episódio de anime diretamente. [Candidato 02 no GitHub](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-02)

O relato de avanço e retrocesso consecutivos é atribuído provisoriamente a Torrentio com TorBox, conforme a descrição específica. O relato genérico de todos os erros no BestCine permanece ambíguo. Formato, codec, resolução e tecla efetivamente usados ainda são desconhecidos. O mesmo código de entrada de seek já existia antes do Candidato 02.

## Compatibilidade HTTP por reprodução

- A política estrita continua sendo o padrão. A tela de erro oferece **Permitir nesta reprodução** apenas nos bloqueios estruturados de HTTPS para HTTP ou de um recurso HTTP derivado de uma fonte HTTPS. **Voltar** recebe o foco inicial. O aviso explica que HTTP trafega sem criptografia e que o endereço pode conter dados de acesso. A confirmação retoma a fonte selecionada e reaplica posição e intenção de pausa.
- A autorização fica em memória e pertence à fonte ou episódio aberto. Uma reconstrução da mesma reprodução troca o conjunto de chamadas, cancela o conjunto anterior e mantém a decisão. Ao trocar de fonte, episódio ou sair do player, a autorização é revogada. Uma confirmação ligada a uma tentativa antiga perde validade.
- O cliente de mídia do Media3 usa o mesmo consentimento nas requisições progressivas, adaptativas, de leitura paralela e no probe HTTP de MIME. O cliente segue no máximo oito saltos e mantém as regras de método e corpo. TLS e hostname continuam validados em todos os trechos HTTPS. A origem inclui esquema, host e porta. Requisições derivadas e saltos para outra origem preservam a negociação e `Range` e removem credenciais e headers privados. A retomada mantém a URL de entrada quando o destino pertence a outra origem.
- A alteração fica nos clientes de mídia usados pelo player. As rotas de conta, catálogo, DNS, add-ons e licenças conservam suas próprias configurações. O texto da tela e as evidências usam categorias, hashes e resultados de fixtures. O fluxo real Vip após o primeiro salto aguarda teste na TCL.

## Seek e sincronismo

Os caminhos do controle produzem eventos diferentes. As setas e a barra acumulam prévia até efetivar o seek. As teclas FF/RW chamam `OnSeekBy` no pressionamento. Os 700 ms encontrados no controlador agrupam atualização de progresso e scrobble. Cada seek efetivo ainda chega ao engine com seus parâmetros. O número de cliques por si só não identifica uma transição especial nem a causa da dessincronização.

O AAR versionado expõe `setSeekParameters`, `setScrubbingModeParameters` e `setScrubbingModeEnabled`. O candidato mantém a seleção e o uso atual dessas APIs. O cálculo compartilhado de alvo foi conferido para um comando, cinco e dez comandos, direção alternada, tecla mantida e limites de duração. O diagnóstico local associa pedidos, posição, posição em buffer, estado, intenção de pausa, possibilidade de seek e descontinuidades do Media3. Os contadores existentes de buffering, quadros descartados e underruns continuam disponíveis. Eventos de sessões antigas são descartados na fronteira do callback.

O ambiente Cloud executou os casos JVM, o parser de playlist HLS e os testes de transporte. O emulador e a TCL estavam indisponíveis. As verificações em laboratório cobrem comandos e leitura de bytes por Range. A observação de sincronismo após rajadas, recuperação durante buffering, fonte não seekable, troca de trilha e foco pelo controle remoto depende de execução do player Android. A causa do descompasso segue em aberto. O candidato conserva o comportamento de seek e acrescenta diagnóstico. [Referência Media3](https://developer.android.com/reference/androidx/media3/exoplayer/SeekParameters)

## Validação na revisão compilada `0f3139bcdfac23dfab1f9725dedb04632ac3e57c`

| Execução | Resultado |
| --- | --- |
| FullDebug consolidado | 3824 aprovados · 1 ignorado(s) · zero falhas |
| FullRelease dirigido | 145 aprovados · 0 ignorado(s) · zero falhas |
| Testes do DataSource e transporte | 15 casos |
| Consentimento e cálculo de alvo | 4 casos novos, além da cobertura existente de `repeatCount` |
| FullRelease universal | R8, recursos, quatro ABIs e certificado verificados no APK |
| Foco físico e reprodução na TCL | Pendentes desta entrega |

Os testes cobriram HTTPS estrito com zero chamadas HTTP proibidas, GET e HEAD autorizados, URL assinada e Range 206, proteção de headers, TLS inválido mesmo com permissão, corpo de POST, destino inválido, limite e cancelamento. O teste HLS analisou o manifesto com o parser em uso e leu áudio alternativo, atualizações e segmento HTTP. O teste DASH conferiu a transferência do manifesto MPD e de um recurso por Range no cliente compartilhado. A fixture de transporte DASH não é um ensaio de decodificação. O OkHttp resolvido na JVM e no FullRelease foi 5.3.2. Os AARs reais têm seus hashes no recibo.

A tentativa inicial de compilação identificou uma referência ao foco anterior do botão, corrigida antes da entrega. As primeiras execuções do teste de áudio alternativo apontaram a ausência de `CODECS` na playlist sintética e o comportamento de `TextUtils.isEmpty` no stub Android da JVM. O teste final declara os codecs e reproduz o comportamento de `isEmpty` só enquanto analisa o manifesto. As execuções abaixo usaram a revisão final. O teste ignorado da suíte consolidada usa uma URL real de debrid para aferição de frame rate.

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:testFullDebugUnitTest
BUILD SUCCESSFUL in 2m 39s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:testFullReleaseUnitTest \
  --tests *PlaybackRedirectTest \
  --tests *PlaybackHttpConsentTest \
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
BUILD SUCCESSFUL in 3m 1s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:assembleFullRelease
BUILD SUCCESSFUL in 8m 9s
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

O `versionCode` do APK é 1086 e o pacote é `com.nuvioplus.tv.tclp755`. O certificado coincide com o do Candidato 02. A inspeção do manifesto, DEX e recursos confirmou identidade do launcher, regras de reflexão Media3, bibliotecas nativas, configuração pública de login e TMDB e ausência do atualizador interno. O endpoint público de autenticação respondeu HTTP 200. O APK é avulso. A tag aponta para a revisão compilada e os commits de evidência são posteriores. [Recibo](RECIBO-TCL-P755-Candidato-03.json)

## Reteste com o controle remoto

Atualize o **NuvioTV Plus TCL** sobre o Candidato 02. Teste a troca de episódio dentro da série e a abertura direta do anime que falharam. Quando o aviso aparecer, escolha **Permitir nesta reprodução** se quiser continuar por HTTP. Repita a sequência de avanço/retrocesso no Torrentio com TorBox e observe se áudio e vídeo se recuperam ao soltar o controle. Faça uma checagem rápida dos canais ao vivo que já funcionavam. Uma foto da mensagem exibida basta se uma fonte falhar.
