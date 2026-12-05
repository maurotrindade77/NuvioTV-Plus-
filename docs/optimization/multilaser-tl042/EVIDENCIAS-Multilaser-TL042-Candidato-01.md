# Evidências do NuvioTV Plus Multilaser TL042 Candidato 01

## Revisões e escopo

O checkout Cloud, limpo, estava no commit `abfb1cfafd500401d94f3c8eb339e630475df6aa` na branch `nuviotv-collection-tmdb`. A branch remota Multilaser partia do mesmo commit. A comparação com a revisão documental `2734febffdfc3a8a33f804cedbaa55617b9231ec` confirmou avanço de 78 commits e nenhuma divergência. O commit documental acrescenta dois arquivos de evidência ao código compilado do C07 `6712857c614ee663afadf2bfafec404d75e3a766`. O avanço foi feito pelo GitHub. [Comparação da base inicial](https://github.com/maurotrindade77/NuvioTV-Plus-/compare/abfb1cfafd500401d94f3c8eb339e630475df6aa...2734febffdfc3a8a33f804cedbaa55617b9231ec)

## Matriz de contratos

| Capacidade trazida do C07 | Código ou contrato | Validação desta edição |
| --- | --- | --- |
| TLS, redirects, consentimento HTTP e escopo de credenciais | AppDns, clientes de mídia e CloudStream, legenda e Range | Suítes de rede e comparação de origem |
| Reprodução, conexões e recuperação ao vivo | Media3 local, MPV, player e recuperação de janela | Testes de intenção, recuperação de janela, mídia e fallback |
| HLS e DASH | Limites da sondagem, URI final e chaves AES | Fixtures de prefixo, parser Android e regressões HLS |
| Configurações e memória | MemoryBudget, Coil, limites de chunks e LoadControl | Matriz de sinal low-RAM e fixtures de cache |
| Fontes, histórico e add-ons | Isolamento de busca e plugins, Torrentio/TorBox e Usenet | Grupos dirigidos e ensaio físico de uso |
| Pacote independente | Manifesto mesclado, aliases, FileProvider e atualização manual | Gate de identidade, assinatura e ausência da permissão de instalador |

## Alterações

- O relógio de validade do DNS usa `SystemClock.elapsedRealtime()`. O tempo avança durante a suspensão profunda e o watchdog das fixtures usa seu próprio relógio. O orçamento do resolvedor, a fila, os endpoints e a separação entre gerações de rede foram preservados.
- A sondagem reconhece instruções de processamento e declarações DOCTYPE antes da raiz MPD dentro do prefixo de 512 bytes. O código de inspeção percorre aspas, comentários e subconjuntos internos sem interpretar entidades. O parser continua responsável pelo manifesto completo.
- O toggle considera a intenção de tocar durante buffering. PLAY e PAUSE enviam comandos explícitos. A recuperação com atraso consulta a pausa atual depois de confirmar a instância. O D-pad mantém preview e commit com seek convencional e a perda de interação pode descartar um preview pendente.
- A inspeção do AAR de ExoPlayer confirmou que `setScrubbingModeParameters` escreve os parâmetros e `setScrubbingModeEnabled` altera o estado de ativação. O SHA-256 do AAR do C07 é `d8c5a4357c4672c289164597d0eb1a5088daffdb1b1bdb94fcf5899fc4ad4a95`. O fluxo antigo do app só escrevia parâmetros. A edição remove essa configuração inoperante.
- O cartão e o prefetch de Continuar assistindo usam a mesma requisição Coil para tamanho, blur, imagem e fallback. A consulta ao cache extrai a chave da requisição construída, incluindo o extra que o Coil adiciona à transformação. Alterações no poster original entram na chave. O cache do poster alternativo continua sob o interceptor de fallback.
- A classificação de memória usa o sinal low-RAM do Android junto com heap e RAM conhecida. O limite por tier existente continua em uso. A inicialização preserva os caminhos padrão, personalizado e nativo do player.
- A edição Full usa o pacote `com.nuvioplus.tv.multilasertl042` e a versão `1.2.0-beta.4-multilaser-c01` com code `1091`. FullDebug e benchmark têm identificadores próprios. O painel em Sobre lê os dados locais sob demanda e exibe o último caminho de reprodução disponível. O resumo tem apenas informações de capacidade.

## Resultados

Os dois fluxos finais usaram a revisão `c77888f1fe6ec2bf40882afb5294aa7d3f7d39c7`.

| Validação | Resultado |
| --- | --- |
| Contraprova no C07 | As duas asserções esperadas falharam no C07 com os casos novos de relógio DNS e preâmbulos DASH. O teste do Candidato 01 usou as mesmas fixtures. |
| FullDebug JVM | 3.859 aprovados, zero falhas e um ignorado. |
| FullRelease JVM dirigido | 257 aprovados, zero falhas e zero ignorados. Os filtros do workflow definem o escopo desta rodada. |
| Android API 34, x86_64 | APK de instrumentação compilado, FullDebug instalado e três testes aprovados. O parser Media3 aceitou os manifestos DASH completos e resolveu a referência relativa. O Coil confirmou a reutilização com e sem blur, a identidade após a mudança de fallback e a recuperação pelo poster original. |
| FullRelease, intermediários | Compilação e R8 concluídos. O Gradle converteu os recursos reduzidos e executou `optimizeFullReleaseResources`. |
| APK FullRelease e pré-release | Etapa de empacotamento e assinatura bloqueada pelos segredos da chave permanente do C07. Inspeção do APK, SHA-256 do binário e download pendentes. |

O caso ignorado foi `FrameRateUtilsAfrTest.live test real extensionless debrid MP4 URL detects frame rate`, com a anotação `@Ignore` que exige credenciais ativas para a integração externa. [Testes unitários e Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/47581612530/job/145867106773)

Os hashes dos intermediários são `96e9d05f9da68da89f0d07cb78587016ba1f09faeddd50fef1b6ab884dc19d63` para `mapping.txt` e `53f1bc8c196ce3369b260063a82427cbeda9fad96b65a0c9d344733b7f4bd586` para `resources.txt`. O R8 registrou a distribuição de classes de startup entre arquivos DEX e um aviso de serviço `java.net.spi.InetAddressResolverProvider` no JAR mesclado. As 112 bibliotecas do APK público do C07 são a referência da futura comparação binária. Os fontes nativos e os AARs ficaram sem diferenças na comparação do GitHub. [Compilação e hashes do FullRelease](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/47581615109/job/145867189681)

O gate exige o certificado SHA-256 `0300b3a5a59c75a1facaffffc7cbc1a1ebbaeb6d322eecf33b87df7996c7d209`. O GitHub Actions confirmou a ausência de `NUVIO_RELEASE_KEYSTORE_BASE64`, `NUVIO_RELEASE_KEY_ALIAS`, `NUVIO_RELEASE_KEY_PASSWORD`, `NUVIO_RELEASE_STORE_PASSWORD`. A API de segredos do GitHub respondeu HTTP 403 com a integração disponível. A nova checagem após os testes confirmou a mesma dependência. [Verificação da chave](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/47581612530/job/145874821833)

## Cadeia da compilação

A execução inicial reproduziu as duas falhas esperadas sobre o C07. A importação de dois arquivos Kotlin extensos apresentou um erro de transferência, que foi corrigido e conferido com a leitura integral dos arquivos no GitHub. Na rodada seguinte, a suíte chegou a 3.858 aprovações, uma falha na fixture nova de pausa e um caso ignorado. A fixture passou a representar explicitamente um ExoPlayer em buffering com `playerError = null`. [Contraprovas no C07](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/47575316207) · [Rodada anterior da Multilaser](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/47576812091)

O runner usou Temurin 17, Gradle 8.13, AGP 8.13.2, Kotlin 2.3.0, Android SDK 36 e NDK 29.0.14206865. As dependências do player permanecem nas versões da base, com Media3 DASH 1.8.0, os AARs do fork e Coil 3.3.0. O APK público do C07 foi conferido pelo SHA-256 e contém 112 bibliotecas nativas, os perfis ART e as fábricas de mídia esperadas.

## Televisão física

O relato de 93 minutos contínuos do TCL C07 no BestCine orientou a preservação da infraestrutura de reprodução. O comportamento após aproximadamente 60 minutos no canal e a sincronização A/V depois de seeks rápidos ainda precisam de validação na TL042. Também estão pendentes instalação lado a lado, controle remoto, seleção de áudio e legenda, decoder efetivo, memória em uso real, retomada após suspensão, login e add-ons habituais.

[Reteste simples](RETESTE-SIMPLES-Multilaser-TL042-Candidato-01.md) · [Recibo](RECIBO-Multilaser-TL042-Candidato-01.json) · [Transporte para o TCL C08](TRANSPORTE-COMUM-PARA-TCL-C08.md)
