# TCL P755 · Candidato 04 · Preferência de compatibilidade HTTP

A branch `nuviotv-tv-p755` partiu de `ea3de85016f6564347c555a99ca8a5193be295cc`. A tag `tcl-p755-candidato-04` identifica a revisão compilada `b14818d018efc1ded520ff3a28ee692fd8dafd5d`. Os commits posteriores registram a validação e mantêm a mesma árvore de código do APK. A edição TCL mantém o pacote `com.nuvioplus.tv.tclp755`, o nome **NuvioTV Plus TCL**, o certificado do Candidato 02 e do 03 e o instalador universal avulso. O `versionCode` é 1087. [Download](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-04/NuvioTV-Plus-TCL-P755-Candidato-04.apk) · [Recibo](RECIBO-TCL-P755-Candidato-04.json)

## Comportamento

Em **Configurações → Rede → Compatibilidade HTTP da reprodução**, o modo ativo aparece no cartão de reprodução, abaixo do DNS. **Perguntar a cada reprodução** é o padrão de uma instalação nova, de uma chave ausente ou desconhecida e de uma atualização sem preferência anterior. O modo preserva o consentimento temporário do 03. **Bloquear** mantém o diagnóstico e esconde a oferta de autorização. **Sempre permitir** exige uma confirmação ao ativar. A escolha local persiste entre conteúdos, sessões e reinício da TV. O player cancela as conexões da tentativa anterior ao trocar de fonte ou episódio e abre a próxima com outra permissão transitória.

O `DataStore` local recebe `BLOCK`, `ASK` ou `ALLOW` por gravação assíncrona. Enquanto grava, a interface mantém o valor efetivo e protege contra cliques repetidos. A gravação sobrevive à saída da tela durante o processo. Uma falha de gravação mantém a seleção anterior e aparece na tela. Uma falha inicial de leitura usa **Perguntar a cada reprodução** e permite tentar ler novamente. O arquivo está fora dos perfis/sincronização e contém preferências de dispositivo. A regra de extração o exclui de backup e transferência. A atualização do mesmo pacote reaproveita o arquivo local da instalação.

Cada tentativa carrega o modo antes de construir as fábricas do Media3 e valida a identidade após a espera. Após uma mudança salva, um cliente antigo perde a autorização de HTTP imediatamente. Se já houve um acesso autorizado, o player cancela as chamadas e tenta retomar pela URL de origem, preservando posição cabível e intenção de pausa. Quando a tentativa só usou HTTPS, a retirada da autorização permite continuar suas cargas HTTPS. Um recurso posterior que exija HTTP segue a regra vigente. Dados já obtidos podem permanecer no buffer ou cache. A rota de origem continua referenciada mesmo quando o servidor devolve uma URL em outro esquema, host ou porta.

O escopo é o transporte de mídia coberto pelo seguidor de redirecionamentos do player. Ele mantém HTTPS e hostname validados, isolamento de headers e cookies por origem, regras de método, limite de saltos e URLs de mídia como recebidas. URLs que começam em HTTP, proxies internos e arquivos locais conservam o tratamento anterior. Conta, sincronização, DNS, TMDB, add-ons, DRM e legendas externas mantêm seus próprios clientes. MPV, players externos e sondagens nativas de formato continuam com suas próprias pilhas. O trecho HTTP autorizado trafega sem criptografia. [Risco de tráfego em texto claro](https://developer.android.com/privacy-and-security/risks/cleartext-communications)

## Validação na revisão compilada

| Verificação | Resultado |
| --- | --- |
| FullDebug JVM | 3830 aprovados, 1 ignorado(s), zero falhas |
| FullRelease JVM dirigido | 158 aprovados, 0 ignorado(s), zero falhas |
| Transporte via DataSource de produção | 17 casos controlados |
| Teste de navegação em Android | APK de instrumentação empacotado com PlaybackHttpSettingsTest. Execução em Android pendente. |
| FullRelease minificado | Manifesto, assinatura, alinhamento, R8, perfis e quatro ABIs inspecionados |
| Configuração pública | URL e chave pública de login conferidas pelos valores de referência. Consultas TMDB responderam com IDs de amostra. |
| TCL física | Pendente. O Cloud estava sem TV conectada, sem imagem de emulador e sem aceleração KVM. |

As fixtures executaram o caminho de produção que lê o modo e cria o grant e usaram o DataSource real do Media3. Os testes cobrem a primeira abertura após reabrir um DataStore gravado em disco, fallback de leitura, falha de escrita, gravação em curso, clique atrasado, geração substituída durante o carregamento e queda de autorização durante uma leitura HTTP pendente. Os casos de rede cobrem 307, recurso HTTP direto, HLS com atualizações e áudio alternativo, DASH e Range/206, validação TLS e de hostname, isolamento de cabeçalhos, limites, destino inválido e cancelamento. A cobertura de transições usa as mesmas funções de início e fim que o controlador chama ao trocar conteúdos. A navegação pelo controle, a persistência depois do reinício da TV e os fluxos reais de BestCine e TorBox ainda dependem do reteste físico. O teste ignorado do FullDebug exige uma URL real de debrid.

O APK embarca o Baseline Profile e conserva 112 bibliotecas nativas idênticas às do Candidato 03. A inspeção checou os cinco membros Media3 acessados por reflexão, o seguidor de mídia após R8, a configuração de CloudStream, o manifesto e a ausência do atualizador interno. Os testes de JVM do FullRelease validam a variante, enquanto a inspeção verifica o APK minificado. O GitHub Actions é usado para reconstruir o arquivo transferido, confirmar seu hash e anexá-lo ao pré-lançamento.

Ao revisar os diagnósticos, retirei as URLs completas dos registros de detecção de formato e mantive somente a classe de exceção na falha de conexão. Interrompi a tentativa de FullRelease que antecedeu essa alteração. Os resultados abaixo são da revisão final, já com os diagnósticos sanitizados.

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:testFullDebugUnitTest
BUILD SUCCESSFUL in 3m 27s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:testFullReleaseUnitTest \
  --tests *PlaybackRedirectTest \
  --tests *PlaybackHttpConsentTest \
  --tests *PlaybackHttpModePreferenceTest \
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
BUILD SUCCESSFUL in 4m
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:assembleFullRelease
BUILD SUCCESSFUL in 6m 45s
```

```text
./gradlew --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:assembleFullDebugAndroidTest
BUILD SUCCESSFUL in 24s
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

## Reteste com as configurações padrão e DNS Cloudflare ativo

1. Instale por cima do Candidato 02 ou 03. Confira login e preferências. Ative **Sempre permitir** uma vez na tela **Rede**.
2. Abra diretamente o episódio que falhou e troque de episódio dentro do player. Confira imagem, som e ausência de nova pergunta.
3. Feche e abra o app, depois reinicie a TV uma vez. Confira o modo ativo novamente.
4. Volte a **Perguntar a cada reprodução** e valide a oferta numa fonte que exige a passagem para HTTP. Reative **Sempre permitir** se quiser.
5. Abra brevemente o canal BestCine, o canal secundário e a fonte Torrentio com TorBox já conhecida. O diagnóstico de seek foi preservado. A causa da dessincronização após comandos rápidos permanece em investigação.
