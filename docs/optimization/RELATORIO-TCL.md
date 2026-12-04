# NuvioTV Plus · Relatório da TCL P755

## Complemento 01B

**Decisão atual.** O proprietário autorizou a remoção do atualizador interno para a TCL P755 e a Multilaser TL042. As próximas atualizações serão manuais por APK, com instalação externa. A implementação comum termina em `a7ccc2b2bd0a6ed4caf129e809353aa8fb450e09`. Os APKs de ensaio e a suíte consolidada foram produzidos da integração local `cef0febdb62116ba734c0a71679263ecc200c931` na `nuviotv-tv-p755`. A integração da Multilaser está reservada à próxima tarefa. Nenhum APK desta etapa foi instalado na cópia de uso.

### Remoção e migração limitada

A aplicação deixa de criar o ViewModel, a tela e o banner de atualizações, bem como de consultar releases, baixar APKs, agendar instalação ou pedir confirmação ao instalador. A navegação que ocupava o invólucro do banner permanece na Activity. Em Sobre, a política de privacidade recebe o primeiro foco. Permanecem a versão instalada, os créditos e as licenças. Os modelos de contribuições ainda usados ficam no arquivo compartilhado com o antigo DTO de GitHub. O primeiro build detectou a dependência, preservada na revisão testada.

A migração roda em IO ao iniciar o processo. Verifica os jobs 10020, 10021 e 10022 pelo ID e pelo componente antigo, sem cancelar jobs de sincronização. Remove somente as preferências e os arquivos de atualização de nomes conhecidos. Verifica o caminho canônico de cada entrada do diretório privado antes de removê-la. O valor legado de `downloaded_apk_path` não é consultado.

Para sessões pendentes, o app exige que o pacote alvo e o criador sejam os do próprio app. O pareamento requer também o token `PendingIntent` do receiver legado com o mesmo ID de sessão, consultado com `FLAG_NO_CREATE`. Sessões externas, staged ou sem essa prova ficam intactas. O pareamento pode deixar sessões legadas cujo token já sumiu. Sem receiver registrado, callbacks legados são inertes. A limpeza captura falhas sem reagendar ou iniciar instalação.

### Provas de build e APK

A referência comum mantém os 27 commits de 01A na mesma ordem e acrescenta dois commits transportáveis. Os rascunhos locais de compilação foram agrupados na referência de transporte, com igualdade das árvores resultantes. A integração empacotada difere do head comum apenas nos documentos históricos e nas propostas separadas. Os hashes de árvores e a lista de diferenças estão no recibo e no ZIP. O commit documental vem depois do código testado.

As três variantes de ensaio tiveram o manifesto mesclado, o manifesto empacotado e o DEX inspecionados. O manifesto mesclado de FullRelease também foi verificado. Saíram os três componentes legados e as duas permissões de instalação. Permanecem o receiver de canais, a permissão de boot e o FileProvider com os paths de cache para legendas externas. No DEX não há classes do atualizador, rota de releases nem referências para abrir, criar ou confirmar sessões. A migração conserva somente a inspeção, o abandono de sessão confirmada e a busca de token existente. A ocorrência do MIME genérico de APK no FullDebug vem da tabela de tipos do Ktor, sem vínculo com o instalador. Os APKs incluem os perfis ART. A etapa de empacotamento de `updater_dm` foi removida separadamente. Os cinco membros privados acessados por Media3 foram conferidos no DEX minificado.

A URL e a chave pública de login passaram na verificação com o controle e os smokes de API do TMDB passaram. FullBenchmark usou as regras R8 versionadas de 01A. Nas variantes Debug, D8 distribuiu as classes de startup por vários DEXs. A execução e o efeito dos perfis ART continuam pendentes em Android real. Preparação e comandos estão no ZIP. O ensaio não substitui login autenticado, mutação no Exo real minificado ou coleta física.

| Variante | Pacote | SDK mínimo | Minificado | Login público | TMDB |
|---|---|---:|---|---|---|
| FullDebug | `com.nuviodebug.com` | 24 | não | conferido | aprovado |
| FullBenchmark | `com.nuvio.tv.debug` | 24 | sim | conferido | aprovado |
| PlaystoreDebug | `com.nuvio.appdebug` | 24 | não | conferido | aprovado |

- **FullDebug** · revisão `cef0febdb62116ba734c0a71679263ecc200c931`, versionCode 1083, targetSdk 36, 234383968 bytes, ABIs arm64-v8a, armeabi-v7a, x86, x86_64, debuggable=False, profileable=True. SHA-256 `5e5a317c1f1cc8871b9ba7105c632a83a72875eea70bd1a14e9228f594f72550`. Certificado SHA-256 `57bbdeff41d19c318436eceeb3099d7de9e87cd0ae862936714d713893cde3f8`. Arquivo `/workspace/shared/downloads/TCL-P755-Atualizador/NuvioTV-Plus-TCL-FullDebug-01B-ensaio.apk`.

- **FullBenchmark** · revisão `cef0febdb62116ba734c0a71679263ecc200c931`, versionCode 1083, targetSdk 36, 212045195 bytes, ABIs arm64-v8a, armeabi-v7a, x86, x86_64, debuggable=False, profileable=True. SHA-256 `e088d809e0d697919e1d93da743316384906831c4af10c676d7b06da82e63a73`. Certificado SHA-256 `3c7bdbcbc12b6e686545bcf9cb62f22e5a6533ce30002ec49c60818ff6e97233`. Arquivo `/workspace/shared/downloads/TCL-P755-Atualizador/NuvioTV-Plus-TCL-FullBenchmark-01B-ensaio.apk`.

- **PlaystoreDebug** · revisão `cef0febdb62116ba734c0a71679263ecc200c931`, versionCode 1083, targetSdk 36, 225524188 bytes, ABIs arm64-v8a, armeabi-v7a, x86, x86_64, debuggable=False, profileable=True. SHA-256 `d87e21870085a9afeea7c661402071419ff41c9cfd0942b9cacd720b5cda965c`. Certificado SHA-256 `57bbdeff41d19c318436eceeb3099d7de9e87cd0ae862936714d713893cde3f8`. Arquivo `/workspace/NuvioTV-Plus-/app/build/outputs/apk/playstore/debug/app-playstore-universal-debug.apk`.

### Testes e limites

| Rodada | Casos | Aprovados | Falhas | Ignorados |
|---|---:|---:|---:|---:|
| Controle 01A | 3814 | 3813 | 0 | 1 |
| Dirigidos FullDebug | 59 | 59 | 0 | 0 |
| Dirigidos PlaystoreDebug | 41 | 41 | 0 | 0 |
| Suíte FullDebug 01B | 3798 | 3797 | 0 | 1 |

A suíte JVM final reteve 37 casos de DNS e os contratos de imagem, fallback e allocator do 01A. A diferença reúne 4 novos casos de migração e 20 casos retirados dos contratos extintos.

- Adicionado `core.runtime.LegacyAppUpdateCleanupTest / cleanStateDoesNotCreateOrScheduleAnything`.
- Adicionado `core.runtime.LegacyAppUpdateCleanupTest / enabledLegacyStateIsRemovedIdempotentlyWithoutTouchingOtherData`.
- Adicionado `core.runtime.LegacyAppUpdateCleanupTest / onlyOwnPendingSessionsWithAnExactLegacyCallbackAreAbandoned`.
- Adicionado `core.runtime.LegacyAppUpdateCleanupTest / symlinkAndCleanupFailureDoNotReenableInstallationOrDeleteAnotherDirectory`.
- Retirado com o atualizador `updater.ReleaseSelectorTest / beta channel prefers final promotion over its betas`.
- Retirado com o atualizador `updater.ReleaseSelectorTest / drafts and invalid tags are excluded`.
- Retirado com o atualizador `updater.ReleaseSelectorTest / legacy release title marks beta without tag suffix`.
- Retirado com o atualizador `updater.ReleaseSelectorTest / stable channel excludes GitHub and tag prereleases`.
- Retirado com o atualizador `updater.UpdateBannerPolicyTest / a newer tag is shown after the previous update was dismissed`.
- Retirado com o atualizador `updater.UpdateBannerPolicyTest / automatic check shows a new update when the banner is enabled`.
- Retirado com o atualizador `updater.UpdateBannerPolicyTest / current version never shows as an update`.
- Retirado com o atualizador `updater.UpdateBannerPolicyTest / dismissed update stays hidden during automatic checks`.
- Retirado com o atualizador `updater.UpdateBannerPolicyTest / manual check shows the update despite dismissal and disabled banner`.
- Retirado com o atualizador `updater.UpdateDexMetadataTest / empty index gets no file`.
- Retirado com o atualizador `updater.UpdateDexMetadataTest / levels above every listed one use the open-ended file`.
- Retirado com o atualizador `updater.UpdateDexMetadataTest / levels below the listed ones get no file`.
- Retirado com o atualizador `updater.UpdateDexMetadataTest / listed API levels use their own file`.
- Retirado com o atualizador `updater.VersionUtilsTest / beta identifiers use numeric ordering`.
- Retirado com o atualizador `updater.VersionUtilsTest / current beta naming is recognized as prerelease`.
- Retirado com o atualizador `updater.VersionUtilsTest / invalid remote version is not offered`.
- Retirado com o atualizador `updater.VersionUtilsTest / prerelease for a later minor is newer than current stable`.
- Retirado com o atualizador `updater.VersionUtilsTest / stable channel patch is not newer than later minor beta`.
- Retirado com o atualizador `updater.VersionUtilsTest / stable release is newer than its prerelease`.
- Retirado com o atualizador `updater.VersionUtilsTest / version prefix and build metadata do not affect precedence`.

Os testes de migração usam DataStore real em diretório temporário e fronteiras Android simuladas. Os seis métodos Android foram compilados e empacotados, incluindo foco na tela Sobre e indisponibilidade dos callbacks no manifesto. A execução exige runtime de ensaio autorizado. O teste de preferências de imagem usa armazenamento mockado, portanto a durabilidade do rollback sob falha física de disco permanece a verificar. RGB565 pendente só entra em vigor em novo processo. Voltar pelo launcher pode manter o processo anterior vivo. A fixture de fallback mede coordenação sem negociar TLS/ALPN real.

### Transporte e distribuição

O bundle 01B contém 29 commits comuns. A importação foi conferida em um repositório bare contendo a base `abfb1cfafd500401d94f3c8eb339e630475df6aa`, com comparação da ordem, dos SHAs e da árvore final. O bundle 01A foi superado para a próxima integração e permanece disponível como evidência histórica.

A09 permanece pendente quanto à assinatura compatível e à distribuição. O FullDebug local mantém o pacote, o certificado e o versionCode do FullDebug local 01A. A build do GitHub da execução 46895253173 tem o mesmo pacote e versionCode, com certificado diferente, o que impede substituí-la diretamente com este APK. A compatibilidade com a versão que está de fato instalada na TCL ainda exige confirmar pacote, certificado e versionCode.

## Registro histórico da entrega anterior

As seções seguintes preservam a entrega 01A e seu contexto. Os artefatos, as regras e a decisão sobre atualização vigentes para 01B estão acima.

## Complemento 01A

**Resultado local.** A revisão comum `eb8c329ffd1bf78c583589d17a792b3ea6cbcfad` reúne 27 commits elegíveis. Os APKs foram compilados a partir da integração local `537f5359a8a1eebbe1ebfef9257107ddfcb6bcb6`, com o mesmo código do app e configuração da revisão comum. O ajuste posterior renomeia somente dois métodos de AndroidTest para o D8. A base continua `abfb1cfafd500401d94f3c8eb339e630475df6aa`. O registro da entrega anterior e as propostas A08/A09 foram preservados no histórico da branch `nuviotv-tv-p755`. A referência de transporte exclui as propostas. Nesta etapa, a validação na TCL física permaneceu pendente.

### A12 e contratos do player

O `withContext(IO)` podia terminar com uma escrita durável e descartar o retorno ao ViewModel cancelado. O serviço de imagem do processo agora serializa gravação e efeito. Hardware bitmaps invalida o cache após sucesso e o interceptor continua lendo a escolha a cada request. RGB565 preserva a diferença entre a configuração salva e a usada pelo loader do processo. Se a tela de origem segue ativa, pede o reinício. Ao sair da tela ou encerrar a sessão durante a escrita, a opção salva aparece como pendente no ViewModel reaberto e se aplica no próximo início. Cliques duplicados são idempotentes e uma falha de commit restaura o estado anterior do armazenamento.

O teste JVM usa uma barreira de gravação, limpa o `ViewModelStore`, libera a escrita e confere o estado da interface reaberta e do próximo processo simulado. O teste de rede força 403, HTTP/2 e falha TLS, mede o mesmo deadline nas tentativas aninhadas e confere cancelamento do body e descarte das respostas. A fixture valida coordenação por loopback. Negociação TLS/ALPN permanece no roteiro de transporte apropriado. No allocator, o teste observa os dois campos já alterados antes de o refresh falhar, confere a restauração dos dois estados e a conclusão única como `UNAVAILABLE`.

### Build minificado e configuração pública

O diagnóstico anterior do R8 identificou `lombok.Generated` como anotação com retenção em classe e `sun.net.spi.nameservice.NameServiceDescriptor` no provedor SPI de desktop empacotado pelo dnsjava 3.6.3. Os caminhos Android aqui usam a API de mensagens e endereços do dnsjava. A configuração versionada acrescenta duas regras específicas às variantes minificadas. As regras de preservação do Media3 continuam aplicáveis. Antes dos novos commits, os arquivos de configuração pertinentes eram idênticos aos da base auditada.

O serviço preserva a leitura tardia das preferências, evitando deslocá-la para a injeção do aplicativo. A suíte JVM já havia passado antes desse ajuste de arranque e foi executada novamente sobre o código entregue.

FullBenchmark aceita a configuração pública pelos mesmos arquivos locais do FullDebug, em ordem `local.dev.properties` e `local.properties`. O login público usado foi conferido com o controle autorizado. A verificação de TMDB confere a entrada autorizada no DEX do APK minificado e consulta a API. A receita está em `docs/optimization/BUILD-FULLBENCHMARK.md`. Os checks locais verificam configuração e respostas públicas. A sessão autenticada aguarda ensaio em aparelho.

A inspeção do DEX minificado confirmou estes membros:

- `androidx.media3.exoplayer.DefaultLoadControl.loadingStates` · `.field private final loadingStates:Ljava/util/HashMap;`.
- `androidx.media3.exoplayer.DefaultLoadControl.updateAllocator` · `.method private updateAllocator()V`.
- `androidx.media3.exoplayer.DefaultLoadControl$PlayerLoadingState.targetBufferBytes` · `.field public targetBufferBytes:I`.
- `androidx.media3.exoplayer.ExoPlayerImpl.internalPlayer` · `.field private final internalPlayer:Landroidx/media3/exoplayer/ExoPlayerImplInternal;`.
- `androidx.media3.exoplayer.ExoPlayerImplInternal.backBufferDurationUs` · `.field private final backBufferDurationUs:J`.

A evidência inclui as regras efetivas emitidas pelo R8 e o extrato do mapping. A mutação do Exo real minificado ainda depende da execução em Android.

### Resultados do complemento

| Rodada | Casos | Aprovados | Falhas | Ignorados |
|---|---:|---:|---:|---:|
| Controle 01 | 3807 | 3806 | 0 | 1 |
| Dirigida inicial | 13 | 13 | 0 | 0 |
| Dirigida final | 13 | 13 | 0 | 0 |
| Suíte completa 01A | 3814 | 3813 | 0 | 1 |

A primeira compilação da fixture de reabertura falhou na inferência do mock de Usenet. A correção tipou o mock e vinculou seu fluxo explicitamente. A execução final da fixture está na rodada dirigida final e na suíte completa. As mudanças de contagem foram registradas pelos nomes dos casos no XML.

- Incluído `com.nuvio.tv.core.player.BitrateAwareLoadControlTest / allocator failure after mutation restores all active states and reports unavailable once`.
- Incluído `com.nuvio.tv.ui.screens.player.PlaybackFallbackCallsTest / cancelingHttp1ReachesHttp2AndItsActiveTlsBodyWithTheSameDeadline`.
- Incluído `com.nuvio.tv.ui.screens.player.PlaybackFallbackCallsTest / composedRejectionClosesTheLastBodyAndReturnsTheOriginal403`.
- Incluído `com.nuvio.tv.ui.screens.player.PlaybackFallbackCallsTest / productionPlaybackClientsKeepFallbackCancellationEvents`.
- Incluído `com.nuvio.tv.ui.screens.settings.ImagePreferenceWriteTest / activeRgb565ChangesRequestOneRestartAndRevertingMatchesTheCurrentLoader`.
- Incluído `com.nuvio.tv.ui.screens.settings.ImagePreferenceWriteTest / closingSessionDuringHardwareCommitStillInvalidatesTheCacheOnce`.
- Incluído `com.nuvio.tv.ui.screens.settings.ImagePreferenceWriteTest / closingSessionDuringRgb565CommitLeavesAnExplicitPendingRestart`.
- Incluído `com.nuvio.tv.ui.screens.settings.ImagePreferenceWriteTest / failedWritesCanBeRetriedAndFastChangesAreAppliedInOrder`.
- Substituído `com.nuvio.tv.ui.screens.settings.ImagePreferenceWriteTest / failedCommitCanBeRetriedAndDuplicateClicksHaveOnlyOneEffect`.

A regressão DNS selecionou 37 casos. O único ignorado da suíte final é `FrameRateUtilsAfrTest / live test real extensionless debrid MP4 URL detects frame rate`.

Os quatro métodos instrumentados compilaram. A primeira tentativa de empacotamento atingiu o D8 e falhou por dois nomes com espaços, incompatíveis com DEX anterior a 040. A revisão usa nomes DEX compatíveis. O empacotamento final do teste foi concluído. A execução ficou pendente por falta de runtime autorizado. O arquivo `evidencia-android.txt` registra as classes, o comando de instrumentação e o bloqueio local.

### APKs de ensaio e distribuição

- **FullDebug** · `com.nuviodebug.com`, v1083, minSdk 24, targetSdk 36, 234725403 bytes, ABIs arm64-v8a, armeabi-v7a, x86, x86_64, debuggable=False, minificado=False, profileable=True. SHA-256 `1fc62b1200a4c6c5b4e141f186a9c4b9027680ee49f0ebe0d762c7429f7c6c96`. Certificado SHA-256 `57bbdeff41d19c318436eceeb3099d7de9e87cd0ae862936714d713893cde3f8`. Backend público conferido. Smoke TMDB aprovado. Arquivo `/workspace/shared/downloads/TCL-P755-Complemento/NuvioTV-Plus-TCL-FullDebug-01A-ensaio.apk`.
- **FullBenchmark** · `com.nuvio.tv.debug`, v1083, minSdk 24, targetSdk 36, 212390891 bytes, ABIs arm64-v8a, armeabi-v7a, x86, x86_64, debuggable=False, minificado=True, profileable=True. SHA-256 `c2b42501e06c7d196b73b5baeb7e4d4f93a423c95f7436a7644fc21a2747879b`. Certificado SHA-256 `3c7bdbcbc12b6e686545bcf9cb62f22e5a6533ce30002ec49c60818ff6e97233`. Backend público conferido. Smoke TMDB aprovado. Arquivo `/workspace/shared/downloads/TCL-P755-Complemento/NuvioTV-Plus-TCL-FullBenchmark-01A-ensaio.apk`.

Os perfis ART foram inspecionados no APK. O D8 do FullDebug voltou a sinalizar símbolos ausentes no perfil de arranque e classes de startup distribuídas em três DEX. A aplicação em runtime, a fluidez, o comportamento no Exo real, a estabilidade e a paridade audiovisual ficam no roteiro físico. A instalação atual e seu certificado continuam por verificar antes de uma atualização compatível. A identidade de assinatura e o canal de distribuição permanecem pendentes.

### Transporte para a Multilaser

O bundle 01A contém 27 commits comuns, incluindo os 19 anteriores na mesma ordem. Foi importado em repositório bare com a base indicada, com verificação de SHA, árvore, ordem e conectividade. O SHA-256 é `75c7920a2222d1266cc0715ae73a709b0575a2360e6573cb8d3e496b94e31b16`. O bundle anterior ficou superado para a próxima integração e continua disponível como evidência histórica. A branch Multilaser permanece na base de referência.

## Registro histórico da entrega TCL anterior

As seções seguintes reproduzem o relatório da primeira entrega. Versões de APK, contagens e pendências históricas descrevem aquela etapa. Os dados atuais do complemento constam acima.

**Resultado.** A suíte JVM FullDebug da base reproduziu cinco falhas. No código entregue, 3.806 casos passaram, 1 permaneceu ignorado e nenhum falhou. Os dois testes de localização por ICU foram transferidos para Android. A implementação corrige busca, espera no arranque, cache progressivo, cancelamento de reprodução, coleta do HUD, confirmação de overrides, persistência e trabalho redundante de coleções. Ganho de fluidez, compatibilidade do firmware e estabilidade de reprodução na TCL continuam sem medição física.

## Proveniência

Origem `maurotrindade77/NuvioTV-Plus-`. O checkout inicial estava limpo em `nuviotv-collection-tmdb`. As três referências personalizadas locais e de origin coincidiam em `abfb1cfafd500401d94f3c8eb339e630475df6aa`. Foi usado o checkout da branch já existente `nuviotv-tv-p755`. A árvore auditada e a base efetiva coincidem. Conferidos instruções aplicáveis, CONTRIBUTING, estado, refs e ancestralidade antes da edição. A Multilaser e a base comum continuam nas suas referências anteriores. A implementação comum termina em `f1797e8a862f27db847b64e3550e5876aa695d05`. As propostas independentes levam o histórico a `b6a829ddb214e8775756683e256dcdc8c34e6244` antes deste registro. Este relatório e o recibo ficam no commit seguinte para evitar autorreferência. Nenhum commit exclusivo de TCL. Entrega local sem push ou publicação.

## Decisões de engenharia e cobertura

As referências de linha apontam para a revisão de implementação. Os nomes de arquivos Kotlin abaixo ficam em `app/src/main/java/com/nuvio/tv`, salvo indicação de outro source set. As evidências JVM correspondem à variante FullDebug. Cancelamento, bytes do allocator e projeção de listas são comportamentos verificáveis localmente. Latência do controle, pressão de memória e qualidade audiovisual exigem a TCL.

| ID | Mudança, evidência e localização | Verificação que ainda importa na TCL |
|---|---|---|
| A01 | `core/diagnostics/SentryInitializer.kt:31,109`. O arranque retorna antes de ler o DataStore. Há um observador por processo, DSN vazio evita a coleta, erro de leitura de I/O retenta, estados consecutivos iguais são suprimidos. A leitura ocorre no escopo de aplicação e init/close continuam serializados na Main. O cliente Sentry Android 8.47.0 inclui integrações de ciclo de Activity e callbacks na Main. O default de preferência ausente continua true. Falhas anteriores à primeira leitura poderão escapar à captura. Teste com atraso, erro e alternância em SentryPreferenceObserverTest. | Tempo até primeiro desenho e interação com preferência persistida ligada/desligada e DSN público de ensaio. O relato de lentidão inicial não foi cronometrado. |
| A02 | `ui/screens/player/PlayerMediaSourceFactory.kt:180,746,789`, `VodCachePreparation.kt:11`, `PlayerRuntimeControllerInitialization.kt:1160` e `PlayerRuntimeControllerStreams.kt:1073`. Espaço, índice e reconstrução do cache progressivo opcional ficam em IO. Um trabalho compartilhado pertence ao processo. Cada player abandona apenas a sua espera e verifica a sessão depois da suspensão. O cache publicado pode servir ao próximo consumidor. `checkInitialization()` revela a falha de índice retida pelo AAR. A instância recusada é liberada, diretório bloqueado é preservado, a recuperação é limitada a uma repetição e a falha deixa o caminho direto disponível. Resize do cache em uso continua adiado. | A fixture Android VodCacheIndexContractTest cria uma falha de diretório isolado e verifica erro retido e desbloqueio. A execução ainda depende de Android. Forçar falha real de SQLite em cache descartável de ensaio, comparar primeiro play/seek/saída concomitantes e rebuild com cache ligado. Testes JVM cobrem o coordenador e a política de repetição. A cobertura de SQLite depende do Android. HLS/DASH ignoram a preparação e MPV tem pilha própria. |
| A03 | `PlayerDebugStatsOverlay.kt:78,148,321` e `PlayerViewModel.bufferDiagnostics`. HUD lê ART, heap nativo do processo e allocator da sessão (ativo, disponível e footprint) separadamente e apresenta o alvo configurado. Zero é valor válido. Uma medição da sessão anterior é descartada, a ausência de allocator ou alvo aparece como indisponível. A amostragem de aproximadamente 1 s fica em IO. PSS, memória gráfica e codec vêm de fontes próprias. | Ligar e desligar HUD e comparar leitura com o mesmo player, após seek e na saída. Nenhum desses contadores individualmente mede a memória total da TV. |
| A04 | `ui/screens/settings/MemoryBudget.kt` e `NuvioExoPlayerPerformanceHelper.kt`. Sem pressão de memória física demonstrada. O alvo configurado e a retenção ficam distinguíveis de bytes em uso. Preservados heap efetivo/largeHeap, limites dos chunks e `prioritizeTimeOverSizeThresholds` (custom true, modo nativo false). | Medir Home, bitmaps, allocator, Range, surfaces, codec, MPV e sidecar juntos no cenário que os utiliza. Só variar um consumidor após observar pressão/LMK e comparar com rebuffer e qualidade. |
| A05 | `ui/screens/collection/FolderDetailViewModel.kt:220,1753`. O observador de “visto” projeta itens quando muda a identidade do snapshot de abas. Mudanças só de seleção evitam o flatMap. Outras emissões que substituam as abas seguem a projeção normal. Não foi alterado o carregador parcial, a ordem dos catálogos, a aba Todos ou a paginação. `FolderCatalogLoadingTest` conta o trabalho numa coleção sintética extensa. | D-pad rápido em coleção real, foco ao voltar, marcadores, paginação e isolamento de add-on lento. O tempo da fixture não mede frames da TV. |
| A06 | `ui/screens/player/ParallelRangeDataSource.kt`, sharedExecutor, read(ByteArray), read(ByteBuffer), close. O SampleDataQueue do AAR usa a interface de leitura ByteBuffer quando reader e destino permitem, e usa o caminho byte[] nos demais casos. A espera curta observada no byte[] não se aplica a toda reprodução. Com trace local ativo, o app amostra a fila ao submeter/iniciar trabalho e os chunks ociosos após close. São amostras pontuais, sem garantia de registrar o pico. Gates, leases, prioridade, política de rejeição, polling e workers continuam os da base. | Medir backlog, espera, bytes/offsets, cancelamento e reaproveitamento em progressivo elegível. Só considerar mudar o executor com evidência de saturação e teste de que todo futuro termina até na rejeição. |
| A07 | `ui/screens/player/PlaybackFallbackCalls.kt:15`, `PlaybackConnectionEvents.kt:132`, `PlayerPlaybackNetworking.kt:99,123`. As Calls filhas de fallback TLS/HTTP2 herdam o prazo restante quando há deadline e continuam canceláveis pelo pai até fechar o body. Falha do retry conserva o 403 original legível. O sucesso transfere o body e fecha a resposta preterida. Sem novo timeout curto para streams longos. O OkHttpDataSource do fork enfileira a Call e cancela na interrupção da espera. Fixture controlada verifica 403→200/403/500/IOException, Range, host aprendido e bloqueio/cancelamento/prazo em servidor loopback e cancelamento durante leitura do body já entregue. | Trocar e sair de fonte durante leitura longa, validar um servidor autorizado e o player real. A política TLS existente ainda tem o risco A08. |
| A08 | Proposta isolada em `propostas/trust/`. A fixture cobre origem, certificado, porta, redirect, CDN, downgrade e delegação específica com valores sintéticos. O trust-all de add-ons e o fallback/reaplicação de headers existentes continuam sendo um risco. | Falta decidir origens, certificados e headers admitidos pelo proprietário, e validar as CDNs particulares em transporte real antes da ativação. |
| A09 | Proposta isolada em `propostas/signing/`. O workflow FullDebug cria identidade efêmera. Há nomes de secrets de assinatura referenciados pelo workflow de release. A consulta de nomes recebeu HTTP 403. O usuário escolheu a base anterior à remoção do updater e informou ter desligado a busca automática no aparelho. O caminho manual oficial continua disponível. | Certificado público instalado, autorização para uso da chave compatível e decisão de canal. Sem eles, a promoção do APK e atualização in-place estão bloqueadas. Rollback distribuído pode exigir signer compatível, compatibilidade de schema e versionCode maior. |
| A10 | `core/player/BitrateAwareLoadControl.kt:46,120,141`. A solicitação expõe estados solicitado/agendado/aplicado/indisponível/encerrado. Resolução dos campos precede a mutação. A aplicação inclui rollback em falha, conferência nos loading states e despacho para o looper de playback. O controller associa o controle ao dono Exo e o aposenta antes de liberar o player. O estado visível de back buffer depende da confirmação. O teste instrumentado OverridePlaybackLooperTest usa HandlerThread e verifica callback único ao aposentar um pedido em fila. Os testes JVM exercitam falta de looper, estado incompleto, dois PlayerIds, restauração e sessão encerrada. | Exercitar Exo real minificado no looper, override/restauração e callbacks após trocar episódio. Build e fake interno não comprovam o contrato privado em execução. |
| A11 | `ui/screens/search/SearchViewModel.kt:261,355,497,534`. Tanto botão como IME chegam ao mesmo evento. Texto vazio ou só espaços invalida os trabalhos, linhas, consulta submetida e sugestões. Geração da busca impede callback antigo de publicar mesmo quando o usuário redigita o mesmo texto. Entre letras continuam válidas as sugestões úteis. | Limpar no IME da TCL e no botão, inclusive durante busca lenta. Conferir foco após voltar e resposta no D-pad. |
| A12 | `ui/screens/settings/AdvancedSettingsViewModel.kt:170`. O commit durável migra para IO. Um mutex serializa cliques. Apenas um commit confirmado atualiza estado e executa o efeito (reiniciar para RGB565, limpar memoryCache para hardware bitmaps). Falha deixa o ajuste e a tentativa seguinte disponíveis. | Reinício real, preferências após morte do processo e invalidação da Coil no aparelho. |
| A13 | `data/repository/TraktAuthService.kt:271` e testes de refresh com credenciais sintéticas. 400 de refresh invalida a sessão e impede uma segunda chamada. O código 503 conserva o estado e admite uma segunda tentativa. O caminho de produção continua exigindo as credenciais configuradas. `HeroMetadataFormatterTest` exercita composição pura. O teste em `app/src/androidTest/.../HeroRuntimeLocaleTest.kt` usa ICU real com Locale.US e restaura o locale. | Executar os dois casos instrumentados de ICU e verificar a apresentação no idioma da TV. |
| V01/V02 | `MainActivity.kt:1428`, `PlayerPlaybackAnalyticsDiagnostics.kt:318`, `CloudflareDns.kt:183`, módulo `baselineprofile`. StartupTimingMetric usa o primeiro desenho, o trace local API 29+ marca o primeiro D-pad tratado e o commit de frame subsequente, o evento do renderer marca primeiro frame real. READY permanece distinguível. Métricas de fila DNS/Range e cancelamento HTTP são locais e não carregam URLs/contas. O benchmark com perfil exige BaselineProfileMode.Require. | Correlacionar input com mudança visual e apresentação real no trace e confirmar o destino do foco. Medir o estado de compilação em runtime. |

### Regressão de DNS, reprodução e escopo

`core/network/CloudflareDns.kt:154,169,366` e `AppDns.kt:66` preservam A/AAAA paralelos e coalescência por nome, quatro nomes ativos, até 24 em espera, até 750 ms na fila, orçamento total de 8 s, espera limitada pela segunda família, TTL/cache, bootstrap e diagnóstico sem cache. O painel testa example.com. Troca de rede invalida o cache/diagnóstico. O AppDns pode repetir uma vez na nova geração dentro do orçamento. A suíte final selecionou 37 casos em seis classes CloudflareDns, incluindo cache negativo, resultado parcial, falha, fila e resposta obsoleta. AAAA descreve a resposta DNS. O endereço de transporte do servidor é outra medida. O lookup síncrono do OkHttp não recebe a Call consumidora. Cancelar um transporte DoH numa troca de rede não equivale a cancelar imediatamente cada consumidor.

As conexões configuradas com AppDns, incluindo clientes cobertos de add-ons e as fontes HTTP do player interno Media3, conservam o modo selecionado no início do processo. Os IPs de bootstrap, validação TLS do DoH, DNS Android, retomada, legendagem, HLS/DASH, MPV, Usenet e saídas de áudio mantêm sua configuração anterior. MPV, sidecar NNTP, players externos e protocolos que abrem sockets próprios precisam ser verificados nos respectivos caminhos. Não houve alteração de player por falha de DNS, limites de buffer, defaults de qualidade, dependências, AARs, ABIs, schemas ou campos técnicos enviados ao perfil. O acesso seletivo a servidor de ensaio é suficiente para a regressão; não é preciso obter credenciais reais de add-ons para reproduzir os testes JVM.

O AAR `app/libs/lib-datasource-release.aar` tem SHA-256 `44c07852a524e43bc978f8e816c9b2680a0e3a999bec09d8049509a3db898d0e`. A inspeção de classes do artefato confirmou que getCacheSpace devolve o contador e checkInitialization propaga a falha retida. Nos AARs de Exo/OkHttp foram conferidos DefaultAllocator, SampleDataQueue e OkHttpDataSource. O interior do MPV/FFmpeg e o funcionamento de MediaCodec no firmware não foram inferidos a partir desses contratos. Perfil do aparelho e ajustes técnicos permanecem locais segundo ProfileSettingsSyncService.


## Ensaios locais e evidência

JDK 17.0.19, Gradle 8.13, AGP 8.13.2, plugin Kotlin 2.3.0, SDK Android 36 e Build Tools 35.0.0. O ambiente tem cerca de 32 GiB por cgroup e cota de quatro CPUs. Builds incrementais, offline quando indicado, sem concorrência entre invocações Gradle. O tempo de build inclui os vários APKs e o processamento do perfil.

| Rodada | Casos | Aprovados | Falhas | Ignorados | Gradle |
|---|---:|---:|---:|---:|---|
| base-foco | 29 | 24 | 5 | 0 | BUILD FAILED in 18s |
| base-completa | 3796 | 3790 | 5 | 1 | BUILD FAILED in 2m 35s |
| intermediaria | 3803 | 3801 | 1 | 1 | BUILD FAILED in 4m 22s |
| consolidado-pre-marcador | 3805 | 3804 | 0 | 1 | BUILD SUCCESSFUL in 6m 3s |
| antes-do-recibo | 3806 | 3805 | 0 | 1 | BUILD SUCCESSFUL in 5m 38s |
| final | 3807 | 3806 | 0 | 1 | BUILD SUCCESSFUL in 2m 55s |

As cinco falhas reproduzidas na base foram as seguintes.

- TraktAuthServiceTest / refresh token 400 clears credentials and prevents another refresh
- TraktAuthServiceTest / refresh token server error keeps credentials and allows a later retry
- SearchViewModelSuggestionsTest / clearing the field retires the suggestions and the submitted query
- HeroMetadataFormatterTest / formats hours and minutes
- HeroMetadataFormatterTest / drops the minute part when a runtime is whole hours

O resultado final preservou a exclusão de FrameRateUtilsAfrTest / live test real extensionless debrid MP4 URL detects frame rate. Uma primeira tentativa filtrada de candidato falhou na compilação de testes em desenvolvimento. Na rodada ampla intermediária restou um NPE em BitrateAwareLoadControlTest (player delegado sem looper), tratado como indisponibilidade e coberto na rodada seguinte. As contagens vêm dos XML, sem contar filtros vazios.

Na fixture JVM de A05, o resultado foi `folder_projection fixture baselineNs=2494304 candidateNs=1206722 visited=500000/5000`. Vinte abas de 250 itens, 100 emissões geraram 500.000 visitas no caminho original e 5.000 na nova projeção. Os nanosegundos de uma rodada local incluem ruído e custo de fluxo. A contagem demonstra o trabalho evitado, sem inferir latência visual.

Comandos de reprodução usados a partir da raiz, com a árvore local preservada:

```bash
git status --short --branch
git remote -v
git rev-parse HEAD
source /workspace/.nuvio-android/activate.sh
nuvio_debug_gradle --offline :app:testFullDebugUnitTest \
  --tests '*TraktAuthServiceTest' --tests '*HeroMetadataFormatterTest' \
  --tests '*SearchViewModelSuggestionsTest'
nuvio_debug_gradle --offline :app:testFullDebugUnitTest
nuvio_debug_gradle --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:testFullDebugUnitTest :app:assembleFullDebug
```

Nos ensaios finais, a invocação inclui `--init-script /tmp/p755-public.init.gradle`. Esse adaptador de ensaio define apenas o mesmo BuildConfig público de TMDB que a CI obtém do ambiente; a entrada foi lida do campo TMDB_API_KEY do controle com SHA-256 conferido. Não há chave no recibo, no código novo ou nos logs compartilhados. Uma nova compilação na CI pode usar o mecanismo habitual com TMDB_PUBLIC_CLIENT_KEY. A suíte de comportamento de Trakt usa mocks, sem tráfego de conta real. O helper de assinatura usa a identidade local de desenvolvimento.

```bash
source /workspace/.nuvio-android/activate.sh
nuvio_debug_gradle --init-script /tmp/p755-public.init.gradle --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:testFullDebugUnitTest :app:assembleFullDebug
nuvio_debug_gradle --init-script /tmp/p755-public.init.gradle --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:assembleFullBenchmark
nuvio_debug_gradle --init-script /tmp/p755-public.init.gradle --offline --max-workers=2 '-Pkotlin.daemon.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1536m' :app:compileFullDebugAndroidTestKotlin
python3 -m unittest discover -s tests -p 'usenet_prebuilts_test.py'
python3 docs/optimization/propostas/trust/origens_test.py
```

Também usados javap no classes.jar dos AARs efetivos, sha256sum, aapt dump badging/xmltree, apksigner verify --print-certs, inspeção de DEX, manifest e conteúdo ZIP, verificação de backend público pelo script do repositório, git bundle verify e importação independente. O fragmento shell inativo de A09 passou em bash -n, sem acesso a keystore. Os seis testes Python dos prebuilts Usenet passaram; não houve mudança no pipeline nem medição de NNTP em reprodução. A fixture de confiança tem um teste com oito subcasos.


Após a tentativa offline sem os artefatos necessários, as duas tarefas adicionais foram repetidas com os repositórios configurados pelo projeto, omitindo `--offline`. A tarefa abreviada `:baselineprofile:compileBenchmarkKotlin` era ambígua. Repeti com `:baselineprofile:compileBenchmarkBenchmarkKotlin` e os mesmos parâmetros de memória. Executei o smoke de catálogos no FullDebug entregue com `python3 scripts/verify-tmdb-collections.py APKANALYZER APK`. O processo imprimiu somente o resultado das consultas.

O segundo ensaio de FullBenchmark acrescentou `--init-script /tmp/p755-desktop-spi.init.gradle`. Esse script usa `androidComponents.finalizeDsl` para passar um arquivo adicional apenas a `android.buildTypes.getByName('benchmark').proguardFile(...)`. O arquivo contém exatamente as duas regras sugeridas pelo R8. O APK resultante tem rótulo de ensaio e a árvore do aplicativo é a da revisão de implementação, ainda que o metadado VCS registre os documentos de proposta adicionados na mesma branch.

```pro
-dontwarn lombok.Generated
-dontwarn sun.net.spi.nameservice.NameServiceDescriptor
```

- FullDebug final passou na suíte completa e no assemble. O APK universal é ensaio local. Seu certificado difere do FullDebug aprovado no GitHub Actions. Android só aceita atualizar a mesma identidade de pacote com assinatura compatível.
- O script verify-tmdb-collections.py leu o campo público a partir do APK FullDebug entregue. As chamadas retornaram títulos de Filmes, Séries e Netflix no Brasil, além dos IDs IMDb dos dois exemplos. O script full-debug-backend.py confirmou a URL e a chave pública do projeto Nuvio no APK.
- As tentativas offline adicionais falharam ao resolver dependências. FullBenchmark citou módulos Android do Supabase e o teste instrumentado citou Compose Test e AndroidX Test. Repeti ambos com resolução pelo registro configurado do projeto.
- O FullBenchmark com a configuração original parou no R8. dnsjava 3.6.3 referencia a anotação lombok.Generated e a SPI antiga sun.net.spi.nameservice.NameServiceDescriptor. A busca de uso no código Android encontrou as classes de parsing/endereços, sem chamadas ao provedor desktop. O R8 gerou duas regras específicas para essas referências.
- FullBenchmark com a adaptação local compilou com R8. Gradle registrou BUILD SUCCESSFUL in 19m 44s. As regras locais servem ao ensaio. A compilação minificada com a configuração do checkout ainda precisa de uma decisão sobre as regras.
- Testes instrumentados compilaram. Registro Gradle: BUILD SUCCESSFUL in 24s. A execução em Android e o contrato de reflexão no player real permanecem pendentes.
- Módulo baselineprofile compilou a variante benchmark. A primeira invocação usou um nome de tarefa ambíguo. A tarefa exata registrou BUILD SUCCESSFUL in 13s. A aplicação de perfil depende de runtime.
- O FullBenchmark local compilado herda o caminho de configuração de release. O BuildConfig gerado continha SUPABASE_URL e SUPABASE_ANON_KEY vazios e o APK ficou sem o backend público de login esperado. O TMDB público foi confirmado. O arquivo serve à inspeção estática minificada e fica no diretório de build. Para uma comparação autenticada futura, alimentar a configuração pública NUVIO_SUPABASE_URL/NUVIO_SUPABASE_ANON_KEY pelos campos aceitos pelo build e repetir a verificação do APK antes de um ensaio na TV.
- Perfis ART foram encontrados nos APKs indicados. FullDebug emitiu alertas de símbolos ausentes no Startup Profile e de distribuição por três dex. Aplicação do perfil, leitura de perfis pelo ART e impacto dependem da execução.
- Login, navegação, retomada, legendas e capacidades audiovisuais não foram exercitados em aparelho. As verificações de APK e API não substituem a sessão autenticada. Distribuição bloqueada até conferir o signer instalado e decidir identidade/canal.

## Artefatos inspecionados

A tabela lista APKs universais. ABIs verificadas nas entradas lib/ de cada APK. Perfis incorporados e seu efetivo uso no aparelho são evidências diferentes.

- **controle**, controle aprovado. `com.nuviodebug.com` v1083, 234695595 bytes, API mínima 24, targetSdk 36, debuggable=False, R8=False, profileable por shell=True. ABIs arm64-v8a, armeabi-v7a, x86, x86_64. SHA-256 `82eaa98fea4ddc35b1abb2598cd671822aeb09f95250f1419e18c0fbc3147862`, cert. SHA-256 `82869b3e7231e61cb9c2257317575280e88d3ab60d0b7b0040d1613d3dd12c73`. Perfil assets/dexopt/baseline.prof, assets/dexopt/baseline.profm. Revisão no APK `abfb1cfafd500401d94f3c8eb339e630475df6aa`. Configuração pública de login verificada. TMDB público verificado. Arquivo `/workspace/.nuvio-android/tmdb-actions-46895253173/app-full-universal-debug.apk`.
- **FullDebug**, ensaio. `com.nuviodebug.com` v1083, 234722915 bytes, API mínima 24, targetSdk 36, debuggable=False, R8=False, profileable por shell=True. ABIs arm64-v8a, armeabi-v7a, x86, x86_64. SHA-256 `85c083819b5d836a4b885bf4b7d16bf6857afd83dacaed994a5a5ea382c7b89b`, cert. SHA-256 `57bbdeff41d19c318436eceeb3099d7de9e87cd0ae862936714d713893cde3f8`. Perfil assets/dexopt/baseline.prof, assets/dexopt/baseline.profm. Revisão no APK `f1797e8a862f27db847b64e3550e5876aa695d05`. Configuração pública de login verificada. TMDB público verificado. Arquivo `/workspace/shared/downloads/TCL-P755/NuvioTV-Plus-TCL-FullDebug-ensaio.apk`.
- **FullBenchmark**, ensaio. `com.nuvio.tv.debug` v1083, 212385883 bytes, API mínima 24, targetSdk 36, debuggable=False, R8=True, profileable por shell=True. ABIs arm64-v8a, armeabi-v7a, x86, x86_64. SHA-256 `755dc941f1a0f514608b4b6f2b916874f3e6af1b3c7efc23db4929212f759002`, cert. SHA-256 `3c7bdbcbc12b6e686545bcf9cb62f22e5a6533ce30002ec49c60818ff6e97233`. Perfil assets/dexopt/baseline.prof, assets/dexopt/baseline.profm. Revisão no APK `b6a829ddb214e8775756683e256dcdc8c34e6244`. Configuração pública de login ausente nesta variante. TMDB público verificado. Arquivo `/workspace/NuvioTV-Plus-/app/build/outputs/apk/full/benchmark/app-full-universal-benchmark.apk`.

As bibliotecas .so foram comparadas por SHA-256 com o controle.

- FullDebug. 112 de 112 entradas coincidem com o controle. 0 ausentes e 0 novas ou diferentes. O recibo registra os nomes e os hashes dos AARs conferidos.
- FullBenchmark. 112 de 112 entradas coincidem com o controle. 0 ausentes e 0 novas ou diferentes. O recibo registra os nomes e os hashes dos AARs conferidos.

A inspeção do mapping do R8 e, quando necessário, do DEX mostra 5/5 membros refletidos com nome preservado. O recibo identifica cada membro. O despacho e a alteração de estado no Exo real exigem execução física.

## Roteiro na TCL e critérios de decisão

Não há TV acessível neste ambiente. A enumeração ADB não iniciou o daemon local e não havia endpoint de TV nem dispositivo USB exposto. O proprietário informou o modelo TCL P755. Variante/firmware, API, ABI real, RAM/low-RAM, capacidade térmica, CPU/GPU, decoders, Dolby Vision utilizável e saída de áudio seguem desconhecidos. Não foi criado preset específico. Recolher também a impressão digital pública da instalação em uso antes de considerar uma atualização. Preservar os dados da TV e usar uma instalação de ensaio autorizada e compatível para A/B.

1. Registrar SHA, variante, SHA-256/certificado do APK, versão, `primaryCpuAbi`, ABI aceita, modo do painel, resolução de UI e resolução/fps do stream separadamente. Em ADB já autorizado, coletar `adb shell getprop ro.product.model`, `adb shell getprop ro.build.fingerprint`, `adb shell getprop ro.build.version.sdk`, `adb shell getprop ro.product.cpu.abilist`, `adb shell dumpsys package PACOTE`, `adb shell wm size`, `adb shell dumpsys display`, `adb shell dumpsys thermalservice`, `adb shell df -h /data`, `adb shell cat /proc/meminfo`, `adb shell dumpsys audio`. Anotar rede/transporte e nível térmico no início/fim. Na falta de campos por shell, obter no processo `ActivityManager.isLowRamDevice()`, `memoryClass`, `largeMemoryClass`, `MemoryInfo`, `Runtime.maxMemory()`, `Process.is64Bit()`. Identificar codec/hwdec na sessão. A lista de codecs anunciados só descreve capacidades declaradas. Redigir identificadores, nomes de rede e rotas particulares antes de compartilhar.
2. Usar o controle aprovado para paridade funcional e **duas builds da mesma variante e configuração** para comparar desempenho. Parear também flavor, R8, ABI, debuggable, ART, fonte local autorizada, cache, volume/idioma, rede e firmware. FullDebug e FullBenchmark não formam um par de comparação. Conferir o estado ART por `dumpsys package` ou `pm art dump` se disponível. Executar o benchmark com perfil obrigatório somente em API 28+. O módulo de benchmark utiliza o locale de ensaio; autorizar separadamente sua execução no dispositivo. Abaixo de API 28 usar Perfetto/atrace/gfxinfo conforme suportado e registrar diferença de método.
3. Medir A/A para quantificar ruído antes de definir margens por cenário. Proposta inicial de cinco preparações e 20 pares alternados AB/BA. Registrar n, mediana, dispersão e diferença **por par**. Agregar os frames primeiro por execução. Se sinal e ruído não se distinguirem, ampliar apenas o cenário afetado ou manter o controle. Não estimar p95/p99 estáveis dessa pequena amostra.
4. Início frio com dados existentes e retomada, Home por 180 s, coleções TMDB e add-ons com uma fonte lenta, rolagem, D-pad, apagar o último caractere e refazer a busca. Capturar trace de startup/input/display/CPU e `dumpsys gfxinfo PACOTE framestats` e conferir o foco e o destino visual manualmente. Em API 29+ correlacionar a entrada e o marcador do primeiro frame após D-pad tratado. Não contar requisições concorrentes como intervalos sequenciais.
5. Conteúdo controlado, mesma trilha e qualidade. Selecionar fonte → player → callback real do renderer. Repetir progressivo com Range/seek e cache opcional, HLS, DASH, áudio paralelo, legenda, episódio seguinte e volta à Home. Fazer ao menos 20 min do mesmo trecho, dez ciclos Home→vídeo→seek→Home e um soak separado de 60–120 min. Executar Exo e MPV apenas nas combinações suportadas e registrar decoder, frame drops, rebuffer e saída real. Ensaio principal com HUD desligado. Medir seu custo em par separado.
6. Usar SDR como controle. Ensaiar HDR10, Dolby Vision por perfil, AFR, cadência, resolução, tunneling e áudio efetivos na conexão da TV, com receiver/ARC/eARC se houver. Verificar EOTF/modo da saída quando expostos e sincronismo A/V em trecho com referência conhecida. O início de um vídeo sem decoder identificado e frame real é inconclusivo.
7. Em Ajustes → Rede, registrar preferência e modo ativo no processo. Testar example.com sem cache, rede de ensaio Wi-Fi/cabo, resposta tardia, falha parcial/total e nova tentativa. Abrir vídeo HLS/DASH e legenda em seguida, retornar ao modo anterior no próximo início. Testar suspensão/retomada, cache liberado por proprietário e retorno sem duplicar sidecar/superfície. Não reproduzir falhas em infraestrutura de terceiros.
8. Para cada sessão, salvar somente métricas e trace sanitizados. Recusar perda de foco, progresso, política DNS/TLS, headers de mídia, qualidade, engine escolhido ou saída de áudio. Comparar consumo e retenção junto com interrupções, sem adotar redução de memória que prejudique continuidade. Sem dados físicos suficientes, as constantes atuais continuam a referência.

| Métrica e unidade | Fonte | Base na TCL | Implementação na TCL |
|---|---|---|---|
| Primeiro desenho / primeira resposta visível ao D-pad (ms) | StartupTimingMetric, Perfetto input/frame commit, conferência visual | não medido | não medido |
| Frame time por execução, frames fora do prazo, foco | FrameTimingMetric, gfxinfo, SurfaceFlinger, inspeção | não medido | não medido |
| Clique → primeiro frame real, DNS/HTTP/decoder (ms) | input do sistema, diagnósticos da sessão, marcador do renderer | não medido | não medido |
| Rebuffer (quantidade/duração), drops, áudio e sincronismo | AnalyticsListener, MPV, mídia de referência e painel/receiver | não medido | não medido |
| PSS do processo/sidecar, ART, heap nativo, allocator/pool, GPU, decoder e retenção após repouso | dumpsys meminfo PACOTE e sidecar, HUD e SurfaceFlinger/media.codec quando disponíveis | não medido | não medido |
| CPU em repouso/reprodução, fila Range/DoH, cancelamento e tentativas | Perfetto sched/freq, counters locais, origem controlada | não medido | não medido |
| ANR, crash, LMK, temperatura, retorno após suspensão, qualidade de HDR e áudio | application exit-info quando disponível, thermalservice, observação da saída | não medido | não medido |

Somar PSS só entre processos distintos e com atribuição documentada. Os subconjuntos do mesmo processo, alocações gráficas compartilhadas e alvos configurados têm sobreposição. Após o encerramento de cada ciclo, colher amostras comparáveis em repouso. O teste físico mede retenção e recuperação ao longo do tempo.

Na bancada, usar um diretório por execução. Com o pacote correto no lugar de PACOTE e o dispositivo já autorizado, as coletas somente leitura podem partir destes comandos.

```bash
adb shell dumpsys gfxinfo PACOTE framestats > frames.txt
adb shell dumpsys meminfo PACOTE > memoria.txt
adb shell dumpsys activity exit-info PACOTE > saidas.txt
adb shell dumpsys media.codec > codecs.txt
adb shell dumpsys display > display.txt
adb shell dumpsys thermalservice > termal.txt
```

No Perfetto, habilitar Atrace para o pacote testado, input, scheduling, frequência e a RenderThread, além de FrameTimeline nas APIs compatíveis. Marcar no caderno a fonte, engine, etapa e hora relativa da sessão. Colher meminfo em Home estável, pouco antes de preparar, no pico observado após reprodução/seek e 60 s depois da saída. Inspecionar o trace localmente antes de compartilhar. O log de saída do sistema e as métricas detalhadas de codec variam por versão e fabricante.

Referências oficiais de coleta e compatibilidade. [Desempenho Android](https://developer.android.com/topic/performance/measuring-performance) · [Memória em Android TV](https://developer.android.com/training/tv/playback/memory) · [Analytics do Media3](https://developer.android.com/media/media3/exoplayer/analytics)

## Integração futura e reversão

O JSON ordena os 19 commits comuns e informa dependências, casos, decisões e hashes completos. O bundle contém somente o intervalo elegível. Foi importado contra a base limpa e conferido por SHA, árvore e conectividade. O SHA-256 do bundle é `5a972c85c00308137b36c0afc3014cba22eb2f93485a28079d1ae26b597cbd10`. O código de origem continua disponível no mesmo checkout local. Para transportar, seguir a sequência de `transporte.sequencia_futura` no recibo. Excluir A08/A09 da integração automática enquanto aguardam decisão. Antes de escolher ajuste específico por modelo, completar o roteiro físico. Em caso de regressão, reverter em ordem inversa o grupo afetado junto dos commits dependentes, repetir suas fixtures e validar a paridade em Android. O controle aprovado permanece recuperável pelo SHA original.
