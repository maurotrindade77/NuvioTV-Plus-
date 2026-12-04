# NuvioTV Plus · TCL P755

## Complemento 01C · candidato técnico verificado

**A TCL está em preparação.** O FullRelease técnico existe e está identificado. A versão para uso diário depende da identidade e assinatura da instalação real, da decisão A08 e da execução dos testes físicos na TCL. O bundle contém o histórico local e as ferramentas de coleta. A Multilaser aguarda esse fechamento.

O APK principal para ensaio isolado é `NuvioTV-Plus-TCL-FullRelease-01C-tecnico.apk`. A revisão embutida é `f5f5ef7f3e30c6b1daf94bba00ee5fb2bd045514`, a árvore é `5c359a52b8838d00f7ea69e13b75431c335294ac` e o SHA‑256 é `4a221417c55f19658490d00d7a818350d74cfd1186b7552aa528fb3592ecbe45`. É um APK universal direto. O certificado público SHA‑256 é `57bbdeff41d19c318436eceeb3099d7de9e87cd0ae862936714d713893cde3f8`. A assinatura é a técnica do ambiente, selecionada explicitamente na configuração de Release. O fallback por `CI_USE_DEBUG_SIGNING` ficou desativado. A compatibilidade desta assinatura com a cópia instalada continua por confirmar.

### Identidade e proveniência

O checkout limpo começou em `f5f5ef7f3`, registro documental do 01B. A integração anterior `cef0febdb` é ancestral e o head comum `a7ccc2b2bd0a6ed4caf129e809353aa8fb450e09` preserva os 29 commits e o prefixo de 27 do 01A. Os objetos que permitem comparar a fonte compilada e a do bundle são entregues em `NuvioTV-Plus-TCL-01C.bundle`. O bundle referencia `3a8dfc3bf269316a6226a3a804bac1e92e1b72dd`. Entre o commit do APK e essa referência só foram acrescentados documentos e o coletor da TCL. Os hashes das árvores de `app`, benchmark, Gradle, scripts e workflows coincidem e constam do recibo. A importação foi verificada sobre `abfb1cfafd500401d94f3c8eb339e630475df6aa`.

O FullDebug local 01B tem pacote `com.nuviodebug.com` e o mesmo certificado técnico do FullRelease atual. A build de controle do GitHub Actions 46895253173, também `com.nuviodebug.com`, usa outro certificado. Nos dois casos o applicationId difere do FullRelease atual. Isso impede considerar o arquivo técnico como atualização direta dessas versões. Identificar a instalação real continua necessário, mesmo quando se dispõe de um APK antigo. O FullBenchmark é outro pacote de ensaio.

Nenhum identificador ou versionCode de distribuição foi escolhido por suposição. Se for possível preservar o pacote instalado e usar seu assinante autorizado, a configuração de FullRelease pode refletir aquele applicationId. A versão final seguirá o histórico do pacote e os dados coletados. Se não houver combinação compatível, a alternativa de coexistência usa outro armazenamento e exige verificar que dados a sincronização recupera. As opções e a receita de guarda de chave estão em `ASSINATURA-TCL.md`.

### APKs e configuração efetiva

| Variante | Pacote | Uso | Minificação | Debuggable | Profileable |
|---|---|---|---|---|---|
| FullRelease | `com.nuvio.tv` | Ensaio isolado | sim | não | sim |
| FullDebug | `com.nuviodebug.com` | Apoio técnico | não | não | sim |
| FullBenchmark | `com.nuvio.tv.debug` | Apoio técnico | sim | não | sim |

- **FullRelease** · `NuvioTV-Plus-TCL-FullRelease-01C-tecnico.apk` · 1.2.0-beta.4 (1083) · SDK 24–36 · arm64-v8a, armeabi-v7a, x86, x86_64 · 212696699 bytes. SHA‑256 `4a221417c55f19658490d00d7a818350d74cfd1186b7552aa528fb3592ecbe45`. Certificado `57bbdeff41d19c318436eceeb3099d7de9e87cd0ae862936714d713893cde3f8`.
- **FullDebug** · `NuvioTV-Plus-TCL-FullDebug-01C-tecnico.apk` · 1.2.0-beta.4 (1083) · SDK 24–36 · arm64-v8a, armeabi-v7a, x86, x86_64 · 234383968 bytes. SHA‑256 `9cccd1b9c336bf747bed37327bf7d6c401af78ff8022ce6532fe5f8a3e6e8b3d`. Certificado `57bbdeff41d19c318436eceeb3099d7de9e87cd0ae862936714d713893cde3f8`.
- **FullBenchmark** · `NuvioTV-Plus-TCL-FullBenchmark-01C-tecnico.apk` · 1.2.0-beta.4 (1083) · SDK 24–36 · arm64-v8a, armeabi-v7a, x86, x86_64 · 212045195 bytes. SHA‑256 `795472d20efd74d54050a2acf665116aac71a5489262c250481ad5288f771c7a`. Certificado `3c7bdbcbc12b6e686545bcf9cb62f22e5a6533ce30002ec49c60818ff6e97233`.

O FullRelease usa `IS_DEBUG_BUILD=false` e `SENTRY_ENVIRONMENT=production`. FullDebug e FullBenchmark ativam as guardas `IS_DEBUG_BUILD`. Isso altera diagnóstico de autenticação e playback, preview de nível de acesso, highlighter de Compose e traço de inicialização do player. O campo de variante não define sozinho se o APK é `debuggable`. FullBenchmark herda minificação e redução de recursos de Release e usa as entradas Supabase de ensaio de Debug, com precedência `local.dev.properties → local.properties`. Release lê `NUVIO_SUPABASE_URL`, `NUVIO_SUPABASE_ANON_KEY` e o fallback de `local.properties` e os mapeia para `SUPABASE_*`. A configuração TMDB vem de `local.properties` em `defaultConfig`.

O build usou o backend HTTPS de produção e a chave pública conferidos no APK de controle. O fallback ficou vazio conforme as entradas disponíveis. Conferimos no DEX Release os links de login web e de pareamento, além do backend e da chave. O endpoint `auth/v1/settings` respondeu HTTP 200 com estrutura de configuração esperada usando a chave pública. Os smokes do TMDB obtiveram listas, filtro de provedor no Brasil e IDs do IMDb. Campos opcionais de outros serviços mantiveram defaults ou ficaram vazios conforme o recibo. O login autenticado e a sincronização com conta real seguem para o ensaio.

O manifesto mesclado e o do APK preservam sincronização de canais, `RECEIVE_BOOT_COMPLETED`, FileProvider de cache para legendas e ProfileInstaller. Os componentes e permissões do atualizador do app saíram, assim como o path `updates/` e o asset `updater_dm`. Os DEXs ficaram sem o grafo de consulta/instalação do atualizador e com as fronteiras da migração limitada. O contrato estático dos cinco membros privados Media3 passou no FullRelease e FullBenchmark. As 112 bibliotecas nativas do FullRelease coincidem em bytes com o controle. Baseline Profile está no APK. Startup Profile entra na configuração de build e o R8 registrou classes de startup distribuídas por dois DEXs no FullRelease. A aplicação dos perfis pelo ART permanece por observar. O ZIP inclui manifestos, assinaturas, trechos das regras R8, membros DEX, ABIs e checksums.

### Testes locais e evidências Android

| Rodada | Casos | Aprovados | Ignorados | Falhas/erros |
|---|---:|---:|---:|---:|
| FullDebug | 3798 | 3797 | 1 | 0 |
| FullRelease dirigido | 73 | 73 | 0 | 0 |
| A08 isolado | 62 | 62 | 0 | 0 |

A suíte FullDebug repetiu o 01B por nome e resultado. O caso ignorado permaneceu `FrameRateUtilsAfrTest / live test real extensionless debrid MP4 URL detects frame rate`. Os 37 casos Cloudflare DNS passaram nas três rodadas. A suíte Release também cobriu descoberta de backend, nível de acesso, imagem, fallback HTTP, alocação, migração e créditos. Os XMLs no ZIP omitem stdout, URLs e chaves.

Os seis métodos Android foram empacotados no APK de teste FullDebug e o módulo Macrobenchmark foi empacotado separadamente. O primeiro mira `com.nuviodebug.com` e tem a assinatura técnica correspondente. O módulo Macrobenchmark é self-instrumenting, com alvo de ensaio passado ao runner por argumento. O ambiente não apresentou emulador nem USB e o daemon ADB não conseguiu iniciar no diretório de usuário disponível. O empacotamento é evidência local. A execução dos métodos, o teste de geração/retomada e a mutação no ExoPlayerImpl real minificado dependem de runtime apropriado.

Com FullBenchmark e seu runner já preparados em uma instalação de ensaio autorizada, execute a seleção de startup e frames com o alvo explícito. O comando pode modificar a compilação e o estado da instalação de ensaio.

```sh
adb -s SERIAL_DE_TESTE shell am instrument -w \
  -e class com.nuvio.tv.baselineprofile.NuvioStartupBenchmark,com.nuvio.tv.baselineprofile.NuvioFrameMetricsBenchmark \
  -e androidx.benchmark.targetPackageName com.nuvio.tv.debug \
  com.nuvio.tv.baselineprofile/androidx.test.runner.AndroidJUnitRunner
```

### A08 · proposta isolada

A política TLS/headers atual permanece no APK técnico. Em `049bfb5b81282cc620b414107e2c7a230b0dfec5`, o patch separado propõe validação de TLS nas pilhas gerenciadas, escopo de credenciais por esquema, host e porta e restrição de headers na integração nativa MPV. As rotas gerenciadas com outro destino conservam Range de mídia e aplicam a política a cada salto. O cache de add-ons muda de nome para deixar respostas da política permissiva separadas. A07, DoH e perfil de memória seguem separados. O ZIP tem o patch, seu objeto Git e os resultados de testes reais em loopback TLS, com credenciais sintéticas. A incompatibilidade possível inclui certificados próprios, CDNs que exigem delegação privada e MPV com fontes dependentes de headers. `DECISAO-A08.md` mostra o efeito e as opções para o proprietário. A escolha e o teste nas fontes usadas ainda estão pendentes.

### Matriz de validação física

| Área | Prova local | TCL P755 e ação para concluir |
|---|---|---|
| Identidade | Três APKs e controles conferidos por pacote, versão e certificado | Coletar o JSON da instalação real. Resolver pacote, assinatura e progressão antes da promoção. |
| App e interface | Contratos JVM, migração e empacotamento dos testes Android de foco | Executar os testes Android e o roteiro de Home, busca, foco, Sobre e retomada em instalação de ensaio. |
| Login/sincronização | Configuração pública conferida com endpoint respondendo HTTP 200 | Login pelo proprietário, seguido de favoritos, histórico, progresso e preferências. |
| Vídeo/áudio | DEX minificado, ABIs e nativos verificados | Primeiro frame real, decoder, seek, continuidade, legendas, áudio e cadeia audiovisual. Marcar inaplicável apenas se a ausência do recurso for confirmada. |
| DNS/TLS | 37 casos DoH em cada rodada. Proposta A08 testada localmente em referência separada. | Exercitar modos, troca de rede e endereço remoto IPv6 quando houver. Decidir A08 e repetir as fontes afetadas no APK correspondente. |
| Desempenho | APK Benchmark e runner empacotados, protocolo e coletor entregues | Medir A/A e AB/BA, jank, primeiro frame, CPU, memória, rebuffer e estabilidade. Ausentes dados para alterar A04/A06. |

Foram mantidos budgets, concorrência, presets, dependências e perfis de hardware. Não há baseline físico nem estimativa de ganho nesta etapa. A preparação do coletor teve fixture local de ADB/apksigner para validar seletor, caminhos, certificado, digest e supressão de metadados privados. O formulário simples e os comandos do ensaio estão em `ROTEIRO-TCL.md` e `COLETA-TECNICA.md`.

## Histórico preservado

O 01A cobre allocator, configuração minificada e contratos de imagem/rede. O 01B cobre a remoção do atualizador e a migração restrita. Seus recibos, bundles, XMLs e relatórios continuam separados. A política vigente é atualização manual externa, autorizada no 01B. O 01C encerra a preparação local na branch TCL e deixa a validação em aparelho e a decisão de identidade abertas. A branch da Multilaser continua aguardando, com o conjunto comum preservado.
