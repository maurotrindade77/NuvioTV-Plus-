# Validação do DNS Cloudflare em paralelo

## Revisão e escopo

- Base `116c29db28cdb1cf0d073ec10bf578cf7da2038f` da branch `nuviotv-cloudflare-dns` de `maurotrindade77/NuvioTV-Plus-`. A referência remota e o checkout apontavam para o mesmo SHA.
- Entrega na branch de tarefa `nuviotv-dns-parallel`. A revisão final é o commit que contém este relatório.
- Android TV e Google TV nas variantes FullDebug e PlaystoreDebug. Foram revisados os clientes integrados de add-ons, Supabase, imagens, Media3 HTTP, capítulos, playlists, segmentos, chaves HLS, legendas, sondagens e caminhos auxiliares. A integração usa `AppDns.configure` e os clientes derivados. A proteção do Media3 reconhece as falhas do resolvedor pela classe base `CloudflareDns.LookupFailure`. [Alcance e exclusões do DNS](CLOUDFLARE_DNS.md#alcance)

### Arquivos da entrega

| Área | Arquivos |
|---|---|
| Resolução, transporte e ciclo de rede | `CloudflareDns.kt`, `CloudflareDohTransport.kt`, `AppDns.kt` |
| Diagnóstico e interface | `DnsDiagnostic.kt`, `DnsSettingsContent.kt`, `dns_strings.xml` em `values`, `values-pt-rBR` e `values-pt-rPT` |
| Testes | `CloudflareDnsTest.kt`, `CloudflareDnsFixtures.kt`, `CloudflareDnsConcurrencyTest.kt`, `CloudflareDnsDiagnosticTest.kt`, `CloudflareDnsHttpTest.kt`, `CloudflareDnsNetworkTest.kt`, `CloudflareDnsTlsTest.kt` |
| Documentação | `CLOUDFLARE_DNS.md` e este relatório |

## Comandos Gradle

O ambiente Cloud já tinha JDK 17, SDK Android 36, NDK e dependências Gradle. A execução local usou o cache offline e a assinatura de depuração do ambiente. A primeira compilação ocorreu antes da configuração local de login. Para a validação final, `scripts/full-debug-backend.py prepare` configurou o arquivo ignorado `local.dev.properties` com os valores públicos da distribuição oficial. A validação final executou uma variante por vez com `--offline --max-workers=2 --continue '-Pkotlin.daemon.jvmargs=-Xmx10g -XX:MaxMetaspaceSize=1536m'` após a pressão de memória observada na compilação simultânea. Os comandos de referência são:

```sh
./gradlew :app:testFullDebugUnitTest --tests '*CloudflareDns*' --tests '*SettingsCatalogTest*'
./gradlew :app:testPlaystoreDebugUnitTest --tests '*CloudflareDns*' --tests '*SettingsCatalogTest*'
./gradlew :app:assembleFullDebug :app:assemblePlaystoreDebug
```

| Variante | Testes filtrados | Build local |
|---|---|---|
| FullDebug | 46 aprovados, incluindo 37 de DNS e 9 de Configurações | `assembleFullDebug` concluído. Invocação Gradle em 13 min 17 s. |
| PlaystoreDebug | 46 aprovados, incluindo 37 de DNS e 9 de Configurações | `assemblePlaystoreDebug` concluído. Invocação Gradle em 10 min 40 s. |

Os testes terminaram sem falhas nem casos ignorados. O script `scripts/full-debug-backend.py verify` confirmou nos dois APKs a URL e a chave pública de login, além das ABIs `arm64-v8a`, `armeabi-v7a`, `x86` e `x86_64`. O D8 emitiu avisos sobre a distribuição de classes do perfil de inicialização entre arquivos DEX e o empacotamento foi concluído.

| APK local | SHA-256 |
|---|---|
| `app-full-universal-debug.apk` | `51d87b158d0c21c0766da02e378501f6cde6179ac7be97084bbdbfad5c594cd9` |
| `app-playstore-universal-debug.apk` | `56baf5c8f0cfb1feb161e06a62794925ade45a51539723e1e81f677b06ad4699` |

## Matriz de validação

| Critério | Evidência | Ambiente |
|---|---|---|
| A e AAAA em paralelo, retorno parcial nas duas ordens e ambas lentas | `CloudflareDnsConcurrencyTest` controla cada família por latches e mede o prazo de retorno. Confere também o prazo global com saldo menor que 300 ms e resposta vazia antes da família positiva. | JVM |
| Fila cheia ou expirada, compartilhamento e liberação | `CloudflareDnsConcurrencyTest` ocupa 4 nomes ativos e 24 em espera, compartilha um nome na fila e confirma rejeição transitória do nome extra. Cobre liberação, interrupção, fechamento durante submissão e rejeição do executor na segunda família. | JVM |
| Ordem das rotas, cooldown, vazios e timeouts | `CloudflareDnsTest` registra tentativas por família, simula as quatro rotas, alterna a família com falha e verifica a independência do diagnóstico. | JVM |
| Cancelamento HTTP e isolamento | `CloudflareDnsHttpTest` usa OkHttp real e um servidor local que atrasa o corpo. Verifica `Call.isCanceled`, evento de falha do transporte e o sucesso de um hostname independente. | JVM e HTTP local |
| Troca de rede e orçamento compartilhado | `CloudflareDnsNetworkTest` simula rede perdida com e sem substituta, troca com fila e compartilhamento, segunda invalidação, orçamento da tentativa substituta e callbacks obsoletos. | JVM, callbacks simulados |
| Cache, integridade DNS, bootstrap e TLS | `CloudflareDnsTest` testa ID incorreto, SERVFAIL, NXDOMAIN discrepante, TTL/CNAME, limite do cache, literais, localhost e ausência de fallback. `CloudflareDnsTlsTest` usa TLS local para verificar endereço fixo, cadeia não confiável e hostname divergente. | JVM, HTTP e TLS locais |
| Modo padrão, diagnóstico e textos | `CloudflareDnsNetworkTest` comprova que lookup padrão usa DNS do sistema e que o primeiro DoH é explícito. `CloudflareDnsDiagnosticTest` cobre as 16 combinações, execução única e resultados tardios. Os três recursos localizados compilam nas variantes debug. | JVM e compilação Android |
| Integrações de reprodução e rede real | Revisão dos caminhos HTTP e preservação da proteção do Media3. A reprodução, leitura do diálogo pelo D-pad e troca de rede com conexões reais seguem o roteiro. | Inspeção de código. Testes na TV pendentes. |

## Medições em JVM

Uma execução isolada com Kotlin 2.3.0 e JUnit 4.13.2 passou nos 37 testes de DNS. Os testes imprimem as medições e usam latches para controlar respostas. Os tempos observados incluem a latência de agendamento da JVM no ambiente Cloud.

| Cenário controlado | Resultado observado |
|---|---|
| A rápida com AAAA bloqueada | Retorno após 313 ms desde a liberação da resposta A. Apenas AAAA foi cancelada. |
| AAAA rápida com A bloqueada | Retorno após 301 ms desde a liberação da resposta AAAA. Apenas A foi cancelada. |
| Duas famílias bloqueadas, prazo de teste de 500 ms | Falha transitória após 523 ms de relógio, com ambas canceladas. |
| Pico de 29 chamadores, incluindo um duplicado | 4 nomes ativos, 24 em fila e 8 chamadas de família iniciadas. O hostname duplicado compartilhou a resolução e o próximo nome distinto foi rejeitado. |
| Fila sem vaga, limite de 750 ms | Falha transitória observada após 761 ms de relógio. |
| Fila, espera pela nova rede e nova tentativa, prazo de teste de 850 ms | Falha transitória após 864 ms de relógio. As tentativas de rota da nova geração receberam saldos de 587 e 584 ms. |
| 16 gerações com consultas bloqueadas durante o encerramento | 5 trabalhadores criados para A e 5 para AAAA no pool compartilhado. A contagem de nomes ativos e em espera voltou a zero após cada encerramento. |

## Consultas reais a Cloudflare

Um POST binário de `example.com` foi enviado por `curl --connect-to` em cada rota, usando o proxy do ambiente, URL e verificação TLS para `cloudflare-dns.com`. As respostas foram verificadas pelos campos da mensagem DNS.

| Rota | A | AAAA |
|---|---|---|
| `1.1.1.1` | HTTP 200, TLS validado, resposta DNS válida | HTTP 200, TLS validado, resposta DNS válida |
| `1.0.0.1` | HTTP 200, TLS validado, resposta DNS válida | HTTP 200, TLS validado, resposta DNS válida |
| `2606:4700:4700::1111` | Proxy recusou CONNECT com 403 | Proxy recusou CONNECT com 403 |
| `2606:4700:4700::1001` | Proxy recusou CONNECT com 403 | Proxy recusou CONNECT com 403 |

As rotas IPv6 foram exercitadas em testes simulados. A dupla resposta por transporte IPv4 comprova acesso aos registros A e AAAA pelos endpoints IPv4 do ambiente.

## Emulador e aparelho físico

O ambiente não tem emulador Android instalado, acesso a KVM ou TV conectada. As medições JVM usam respostas controladas e não estimam latência ou uso de recursos em TV. Confirme em Android TV e Google TV a navegação por D-pad, legibilidade, rolagem, reexecução, retorno de foco, autenticação, abertura de fontes HLS/DASH, legendas, sondagens, carga de catálogo e comportamento após trocas Wi-Fi/Ethernet. A validação do failover real inclui evidência de endereço IPv6 no transporte, controle do cache e conexões reaproveitadas. [Roteiro de validação física](CLOUDFLARE_DNS.md#rotas-alternativas-e-troca-de-rede-na-tv)
