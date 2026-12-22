# NuvioTV Plus TCL P755 · C33

## Referências e método

A base é a [C32 publicada](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-32), revisão `0299408e7`. A branch estava em `92912a2ae`, com o relatório e as evidências da C32. As mudanças da [C33](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/924862259cbc9067171d8e2bfb4757ed54a09331) ficaram na branch `nuviotv-tv-p755`.

O estudo separou os pedidos da API dos add-ons, o carregamento HLS pelo player, a latência até áudio e vídeo avançarem e a posição do conteúdo após cada troca. A referência física vem da C31. A comparação controlada usa a C32 e a C33 no mesmo tipo de emulador. Os testes de tráfego usaram respostas locais simuladas, sem acessar o BestCine ou reproduzir credenciais. Os limites reais do provedor e seus critérios para aceitar clientes são desconhecidos.

### Referência da TCL em 22/12/2026

A sessão de SporTV pelo BestCine durou 1h28min29s, com 1h28min27s assistidos em uma única preparação. O painel mostrou Cloudflare observado, primeira resolução em 1 ms, HTTP 200 em 756 ms, primeiro quadro em 1.714 ms, início em 1.990 ms e relógio de áudio em 2.212 ms. Houve zero esperas após iniciar, reaberturas, HTTP 404, descartes e interrupções de áudio. O último formato observado foi AVC 1280 × 720 SDR e AAC estéreo. A média de 3,38 Mbps descreve o recebimento de mídia ao longo da sessão.

As 3.769 respostas coincidem com 1.998 cargas de manifesto e 1.771 de mídia. A última janela de 60,093 s continha 20 segmentos, cerca de três segundos por segmento. Esses números são consistentes com a reprodução HLS contínua. O histórico agregado indicava 11 resultados positivos de fontes, dois de catálogo e um de mídia para o BestCine. O limite de 160 registros e a ausência de cronologia impedem estimar rajadas por segundo ou concluir que todos os pedidos foram aceitos. As sessões de vídeo sob demanda de outros provedores ficaram fora desta comparação.

## Estudo de requisições

Repeti os 40 controles da auditoria anterior antes das mudanças. A primeira coluna de resultados usa a C32. A última usa as classes alteradas e os testes C33. Os testes locais de desenvolvimento aproveitaram a base de classes e o BuildConfig da C32. Os dois conjuntos JVM executados no Actions foram compilados integralmente na revisão C33. O teste de metadados exercita o repositório chamado pela tela. As chamadas aos servidores de teste foram contadas pelos próprios servidores.

| Cenário | C32 | C33 |
|---|---:|---:|
| Mesma busca de sugestão e resultado, 200 sem cache | 2 | 1 |
| Resposta cacheável por 60 s | 1 | 1 |
| Mesma busca, 429 ou 503 com espera de 60 s | 2 | 1 |
| Busca “bola”, duas instalações, 80 ms por tecla | 2 + 1 | 1 + 1 |
| Mesma busca, 500 ms por tecla | 6 + 3 | 3 + 3 |
| Metadados do canal com 200 | 1 | 1 |
| Metadados do canal com 404, 429 ou 503 | 2 | 1 |
| Seis chamadas a cinco recursos após 429 na primeira fonte | 5 | 1 |
| Catálogo com 429, outra fonte e outro catálogo | 3 | 1 |
| Duas buscas vazias com declaração exclusiva de stream | 4 | 2 |
| Oito consultas concorrentes e três sucessivas de fonte útil | 1 | 1 |
| Três recargas explícitas de uma fonte saudável | 3 | 3 |
| Uma busca de fontes e mídia, ambas limitadas, com novas tentativas | 2 | 2 |

O relógio do teclado é virtual, a rede é local e o ritmo é medido pelo servidor. O resultado da digitação lenta contém três termos distintos por instalação. O cache de buscas pertence à ação e ao perfil. O teste de mudança de perfil exige uma nova consulta. Uma repetição solicitada pelo usuário preserva sua função e continua sujeita às pausas da origem.

### O que mudou

- `SearchViewModel` compartilha a primeira página entre a sugestão de 150 ms e a busca de 350 ms, usando o mesmo perfil, instalação, catálogo e termo. O cancelamento de uma sugestão ao confirmar o termo preserva a busca em andamento. A paginação continua separada.
- `MetaDetailsViewModel` chama um único percurso em `MetaRepositoryImpl`. A lista respeita a preferência do catálogo, o tipo, a equivalência entre tv e series e os prefixos do mesmo recurso. Um provedor seguinte pode completar episódios faltantes. Um erro compartilhado não abre outra rodada entre os coletores. Uma ação posterior pode tentar novamente. O caminho direto mantém compatibilidade com URL sem manifesto instalado.
- `StreamRepositoryImpl` só pede metadados depois de uma lista vazia quando o manifesto declara meta para o tipo e o identificador. Um manifesto incompleto que omite esse recurso pode perder resultados que antes dependiam da consulta especulativa.
- `AddonTraffic` compartilha o controle de consultas da API entre manifestos, catálogos, metadados, legendas e fontes. A origem inclui protocolo, host e porta. Os testes verificam 429 e 503 com segundos e data HTTP, bloqueio no sentido inverso, outra porta disponível, limite de prazo e redirecionamento. Um 429 sem prazo válido recebe uma pausa local de 1 s. Um 503 sem prazo permanece repetível. Em redirecionamento com espera positiva, a consulta é adiada e devolve 503 localmente. O aplicativo não agenda uma recarga automática quando a espera termina.
- O limite escolhido é de quatro inícios em uma janela móvel de um segundo e três pedidos simultâneos até os cabeçalhos por origem. Consultas de fontes têm prioridade na fila até que o primeiro pedido tenha aguardado um segundo. Chamadas canceladas saem da fila. Uma busca com muitos catálogos da mesma origem pode demorar mais. A espera fica na memória do processo. Os limites são decisões de engenharia locais. Não representam uma cota publicada pelo serviço.
- O cliente HLS permanece separado. A política de seleção da posição ao vivo, o ExoPlayer, o DNS Cloudflare, os parâmetros de buffer e conexão, os codecs, o MPV e o CloudStream não receberam ajustes de desempenho nesta revisão. O cliente continua declarando a própria versão e validando TLS.

### Contraprovas

A primeira rodada local encontrou um retorno tardio após redigitar o mesmo termo e uma leitura do contador antes de a fila liberar dois pedidos. O produtor passou a consumir o resultado final do fluxo de catálogo. A prova de digitação aguarda as chegadas reais com limite de tempo. A rodada ampliada aprovou 272 testes locais. Os 21 testes C33 foram exigidos nas duas variantes JVM do GitHub. Todos os testes aprovados da C32 também passaram na C33, conferidos por classe e nome.

| Variante | C32 aprovados | C33 aprovados | Ignorados na C33 |
|---|---:|---:|---:|
| FullDebug | 4.154 | 4.175 | 1 |
| FullRelease, seleção de regressão | 703 | 784 | 0 |

O caso ignorado de FullDebug consulta um MP4 externo e exige credenciais ativas de debrid. A seleção FullRelease ganhou os 21 novos testes e 60 testes de busca e metadados já existentes. Os totais de variantes diferentes incluem casos em comum.

## Interface e permanência dos dados

O emulador Android TV API 36 x86_64 aprovou 92 testes instrumentados. Na migração FullDebug C32 → C33, foram 24 etapas em seis combinações de política HTTP (bloquear, perguntar e permitir) e configuração ligada ou desligada. Cada combinação passou por preparação da C32, atualização, reabertura e reinício. Os verificadores exigiram três perfis, preferências de DNS e buffer, favoritos, recentes, retomada, permissões, controles, diário e histórico de uso.

O botão de introdução passou a desenhar o texto, o ícone e a superfície opaca no mesmo quadro de foco. A cor do texto usa a luminância do fundo. O teste acionou o botão e seguiu até as fontes do próximo episódio. Na mesma região das capturas com foco, o contraste medido pelo método de luminância relativa passou de **1,085:1** na [C32](C32/capturas/c32-intro.png) para **19,262:1** na [C33](C33/capturas/c33-intro.png). A medição usa o quadro do teste em inglês, na configuração padrão do emulador. Ainda convém confirmar as transições e a leitura em português no painel da TV.

## Como foram medidas as trocas

A C31 na TV não teve trocas nessa sessão. Para investigar a velocidade, recalculei os tempos da auditoria C31–C32 nos 19 arquivos originais. A diferença mediana por par no tempo até o avanço conjunto foi +71,5 ms, com desvio absoluto mediano de 190,5 ms. O primeiro quadro isolado chegou 39 ms mais cedo na mediana pareada. Já o intervalo entre o quadro e o avanço conjunto aumentou 77 ms nos pares com ambas as leituras. Esses recortes mostram por que medir só o primeiro quadro pode levar a uma conclusão incorreta.

Na nova bateria o controle é a C32 publicada e a candidata é a C33. O gerador produziu 120 segmentos de vídeo com 8.632 marcas visuais, com o mesmo manifesto de hashes da auditoria anterior. Cada ordem de instalação (ACCA e CAAC, A para controle e C para candidata) alterna os APKs no mesmo emulador. As condições incluem atraso escolhido, fontes com referência comum e fontes sem vínculo temporal comprovado. Cada par liga cenário, repetição e ordem. As medidas usam o comando de troca como origem e o primeiro registro de avanço conjunto de áudio e vídeo na nova tentativa como destino. O recuo de conteúdo é uma métrica separada. Os contadores não comprovam sincronismo perceptual.

### Resultado das 72 trocas em 36 pares

| Medida após o comando | Mediana C32 | Mediana C33 | Mediana da diferença C33 menos C32 | Pares com valor maior na C33 |
|---|---:|---:|---:|---:|
| Primeiro quadro | 1.036 ms | 1.107,5 ms | +9 ms | 19 de 36 |
| Relógio de áudio | 1.620 ms | 1.687,5 ms | +58,5 ms | 21 de 36 |
| Avanço conjunto | 1.601,5 ms | 1.591,5 ms | −32 ms | 16 de 36 |

A diferença do avanço conjunto variou de −1.749 a +1.623 ms, com desvio absoluto mediano de 330 ms. A ordem ACCA teve mediana de −96 ms e a CAAC de +197 ms. Por cenário, a mediana das diferenças foi de −138,5 ms com atraso escolhido, −22,5 ms com referência temporal comum e −13,5 ms sem vínculo comprovado. Os sinais mudam com a ordem e o ruído entre repetições é maior que os 32 ms. Os dados não sustentam uma promessa de ganho de velocidade nem demonstram equivalência em hardware físico. Por isso, mantive o algoritmo de troca da C32.

Nas 10.567 leituras ativas dos pares, 5.251 da C32 e 5.316 da C33, o formato de entrada e o do renderizador indicavam 1920 × 1080 a velocidade 1,0. O pico de descartes e a contagem de pedidos de segmentos tiveram diferença mediana pareada zero. Isso não exclui descartes individuais, nem mede a qualidade visual da saída da TCL.

### Posição após a troca e interrupções

- Com referência compartilhada, as duas revisões confirmaram a posição em 12 de 12 trocas. No cenário com atraso escolhido, a C32 confirmou 12 de 12 e a C33 confirmou 11 de 12. A exceção ocorreu em CAAC, instalação 0, repetição 1. O avanço conjunto chegou em 3.021 ms com recuo de 5.746 ms na posição. A marca visual indicava recuo de 5.704 ms.
- Um [teste local separado](C33/validacao/C33DelayedControlTest.kt) reproduziu o cálculo sem correspondência temporal antecipada. Na janela de 60.060 ms, a posição de 17.925 ms deixa 42.135 ms até o fim. A política de atraso escolhido conserva essa margem na janela de 150.150 ms. O resultado de 108.015 ms coincide com o alvo observado. A cena que o gerador conhece está em 114.021 ms. Essa diferença de 6.006 ms explica como o recuo pode ocorrer. Resta investigar por que faltou a confirmação nesta repetição. O resultado merece acompanhamento como possível regressão.
- Sem referência temporal comprovada, o recuo mediano do conteúdo foi de 42,198 s na C32 e 42,080 s na C33. O vídeo continua reproduzindo após a troca. Esses tempos medem conteúdo repetido, e não uma tela parada por 42 s.
- Nos [18 cenários individuais por versão](C33/validacao/ab.csv), o maior intervalo sem avanço no caso de 404 persistente foi de 23,826 s na C32 e 23,873 s na C33. No cenário de lacuna permanente, foi de 23,612 s e 23,877 s. Essas limitações ainda existem. Não se aplicou um salto de posição sem evidência de continuidade.

## Verificações no GitHub Actions

1. A [compilação e os testes JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51172600887) passaram no commit da candidata. A [comparação dos XMLs](C33/validacao/cobertura.json) preserva a contagem por nome e classe, sem afirmar que cada teste manteve exatamente o mesmo conteúdo.
2. No [laboratório integrado](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51172630976), 14 dos 15 jobs executados passaram. O controle longo da C32 terminou o ensaio de reprodução e falhou na verificação visual seguinte. O teste herdado da C31 esperava foco no índice 69. Desde a C32, deve esperar o primeiro cartão.
3. A [correção de teste e automação](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/21e2b4f71779277ca9a6798364ecb23a60b4cea0) isolou a [contraprova da C32](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51181519107). Os oito controles de cabeçalho passaram. O verificador reúne 23 capturas e três ajustes de temporizador. Os dados de reprodução da primeira execução foram preservados. A candidata continuou com o APK da compilação inicial.
4. A [assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51188464012) executou na referência `tcl-signing-v3`, ambiente `tcl-p755-signing`. As 1.100 entradas de conteúdo do APK antes e depois da assinatura coincidem. O aplicativo usa o mesmo certificado da C32. Os hashes das 28 bibliotecas nativas são idênticos. Foram verificados o alinhamento, a configuração do IntroDB, a arquitetura e os esquemas v2 e v3.
5. O [envio pelo Actions](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51188762711) anexou um APK à [pré-release C33](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-33). Comparei os bytes do rascunho com o artefato assinado antes de tornar a pré-release pública. Depois, baixei o arquivo pelo link direto, repeti a comparação e validei a assinatura novamente.

## APK para teste na TCL P755

[Baixar o único APK FullRelease ARM32 da C33](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-33/NuvioTV-Plus-TCL-P755-Candidato-33.apk)

| Campo | Valor verificado |
|---|---|
| Pacote | `com.nuvioplus.tv.tclp755` |
| Versão | `1.2.0-beta.4-tcl-c33` · código 1118 · armeabi-v7a |
| Revisão compilada | `924862259cbc9067171d8e2bfb4757ed54a09331` |
| Tamanho | 72.724.977 bytes |
| SHA-256 | `3ee825d0a776f12dff7298a156a67af9137f5a4740b5898fd72058080a8f7eb8` |

O [recibo](C33/validacao/recibo.json), a [verificação pública](C33/validacao/publicacao.json) e o [roteiro de reprodução](C33/validacao/README.md) acompanham os dados. A leitura independente conferiu os tamanhos e hashes dos [19 ZIPs do Actions](C33/validacao/artefatos.tsv) e recalculou os [36 pares](C33/validacao/independente.csv). Os registros privados da TV ficam fora do repositório.

## O que validar na TV

1. Atualizar sobre a C32 sem limpar dados. Conferir perfil, favoritos, retomada, DNS e autorização de conexão. Verificar a leitura de **Pular introdução** antes e depois de mover o foco e testar a passagem para o próximo episódio.
2. Repetir a sessão de SporTV pelo BestCine por cerca de 90 minutos, com Cloudflare e as mesmas condições da C31. Evitar trocas nessa parte. Registrar o primeiro quadro, a primeira resposta HTTP, o tempo assistido, esperas, erros, repetições, descartes e interrupções de áudio. Avaliar também imagem e sincronia percebidas.
3. Em outra sessão, trocar entre fontes do mesmo canal na posição ao vivo e depois com atraso escolhido. Anotar separadamente tempo sem imagem ou áudio e quantidade de conteúdo repetido. Se houver recuo ou travamento, usar **Marcar problema** e guardar o log avançado e o diagnóstico da tentativa.
4. Conferir uma busca habitual, a ficha do canal e a lista de fontes. O histórico local é agregado. A aceitação do cliente pelo provedor e a ausência de bloqueios a longo prazo permanecem fora do alcance desses testes.
