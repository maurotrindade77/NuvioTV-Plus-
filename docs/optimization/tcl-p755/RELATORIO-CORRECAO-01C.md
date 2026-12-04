# TCL P755 · Correção da preparação 01C

**A TCL segue em preparação para o ensaio físico.** O primeiro passo é identificar a instalação em uso com o coletor de leitura corrigido. O APK técnico FullRelease anterior continua na revisão `f5f5ef7f3e30c6b1daf94bba00ee5fb2bd045514`, pacote `com.nuvio.tv`, versão `1.2.0-beta.4` (1083), com SHA‑256 `4a221417c55f19658490d00d7a818350d74cfd1186b7552aa528fb3592ecbe45`. A árvore do app foi preservada em `dbc7c170e90a31d3f963cc91d0f90fad88484394`. O novo APK é o runner de ensaio. A proposta A08 permanece em referência isolada e a Multilaser aguarda o fechamento da TCL.

## Coletor

O parser aceita o formato `Signer #N in lineage certificate SHA-256 digest` do `apksigner` e preserva a ordem da lineage. Distingue ausência confirmada por verificação integral, ferramenta ausente ou incompatível, timeout, falha e saída não reconhecida. O certificado válido para a API da TV fica registrado mesmo se o histórico estiver pendente. Capacidade de rotação e decisão de atualização exigem análise adicional da lineage e da API.

As consultas obrigatórias de dispositivo, API, pacote e versão precedem o relatório. Consultas opcionais que falham devolvem causas sanitizadas. O relatório parcial preserva o que foi lido. A verificação examina cada APK individualmente, com caminhos remotos, serial e informações de conta fora do JSON. Nove testes com dependências simuladas em Linux cobriram esses contratos, incluindo base e split, timeout, ausência de ferramenta e prevenção de sobrescrita.

## Runner de ensaio

O runner valida o alvo exato e o usuário ativo antes de escrita de idioma ou início de qualquer jornada. O argumento explícito prevalece, com rejeição de conflito com o contexto real. Uma cópia diferente do Nuvio instalada na TV deixa de ser alternativa de seleção. A rotina captura separadamente a propriedade e a configuração do usuário, testa escrita recuperável, confere as alterações e tenta as duas restaurações em caso de falha. Erros da jornada preservam prioridade e as falhas de restauração aparecem como exceções suprimidas. Um encerramento abrupto continua exigindo o roteiro de recuperação documentado.

A configuração anterior de `benchmarkBenchmark` selecionava `fullReleaseRuntimeElements` e enviava `com.nuvio.tv`. O ajuste em `baselineprofile/build.gradle.kts` seleciona `fullBenchmarkRuntimeElements`. A configuração avaliada do plugin e os metadados do APK concordam em `com.nuvio.tv.debug`. A simulação de tarefas conectadas apontou `packageFullBenchmark` e permaneceu sem execução.

Os 16 testes JVM passaram em fronteiras simuladas. O APK `NuvioTV-Plus-TCL-Runner-01C-r2.apk`, compilado de `2c7461e00c6bba75ead3bcc5ed49ba3dd99aa646`, é self-instrumenting e tem pacote de runner `com.nuvio.tv.baselineprofile`. O alvo de reprodução é `com.nuvio.tv.debug`. SHA‑256 `8b12f9343913382ae93e4367a2cf49f1356eb116fd4339e9b679d1b74bf5f47e`. Certificado `3c7bdbcbc12b6e686545bcf9cb62f22e5a6533ce30002ec49c60818ff6e97233`, conferido com o FullBenchmark técnico. A compilação do runner não refez FullDebug, FullBenchmark ou FullRelease do aplicativo.

## Proposta A08 corrigida

O Gradle resolveu NiceHttp 0.4.17 pelo CloudStream v4.7.0. O AAR aponta para a biblioteca externa. O wrapper de produção foi confirmado no artefato resolvido. O cliente gerenciado valida cadeia e hostname inclusive quando a chamada inclui `verify=false`. Na inicialização, uma falha impede a execução da extensão. O cache estrito é separado do anterior. O guard de rede preserva o escopo exato de origem e bloqueia mudanças de esquema mesmo nos clones do wrapper. A proposta conserva os limites já declarados para CloudStream gerenciado, Media3, CDN, MPV e plugins externos. A matriz e as escolhas estão em `DECISAO-A08.md`.

Os **68 testes JVM dirigidos** passaram na proposta isolada, incluindo 6 pela construção real do cliente CloudStream e 37 DNS. Os dois testes TLS da contraprova falharam ao restaurar a opção permissiva do wrapper em loopback. A suíte final rodou após repor a guarda. Certificados, credenciais e respostas dos testes são sintéticos. Não foi gerado APK com A08 ativada.

## Proveniência e pendências

- O bundle principal aponta para `39eb650813ca3e46e5d7f1de4555e4249b9e5647`. A importação sobre `abfb1cfafd500401d94f3c8eb339e630475df6aa` confirmou a ordem dos commits e as árvores. A base comum `a7ccc2b2bd0a6ed4caf129e809353aa8fb450e09` conserva 29 commits.
- O bundle A08 aponta para `9b24d617e19164f021642ef4ce026bd466bd7c35` sobre `f5f5ef7f3e30c6b1daf94bba00ee5fb2bd045514`. O patch consolida a proposta isolada corrigida. Os dois formatos e o ZIP estão identificados no recibo.
- Mudaram o coletor Python, sua fixture e o guia. O módulo `baselineprofile` recebeu guardas de seleção/idioma, a associação Gradle e os testes JVM. O delta isolado A08 contém `ManagedCloudstreamHttp.kt`, os pontos de inicialização e a regressão do cliente. A decisão A08 e a documentação da nova entrega foram atualizadas na branch TCL. O histórico de artefatos 01C permanece separado.
- Nenhuma execução Android, autenticação, migração, reprodução ou medição de desempenho ocorreu na TCL nesta continuação. O candidato de uso diário depende da identidade recebida, da estratégia de assinatura e da decisão A08.

## Primeiro passo na TV

Use o novo coletor de leitura para o pacote que você já usa, seguindo `COLETA-TECNICA.md`, e envie `identidade-tcl-01c-r2.json`.
