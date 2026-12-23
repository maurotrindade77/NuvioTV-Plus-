# NuvioTV Plus TCL P755 · estudo e validação da C34

A referência é a [C33 publicada](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-33), revisão `924862259`, código 1118. A branch `nuviotv-tv-p755` estava em `ae2744f40`, que acrescenta documentação e ajustes de teste. O [primeiro commit da C34](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/7058ab7459c5627245b5a51700e31c563112e90b) contém a implementação inicial. Uma contraprova de recuperação no quinto pedido revelou um custo de 10 s. Por isso descartei esse APK sem assiná-lo. A [revisão final](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/32223f1a7953a63cfab6dc95e96215c6529a0a36) corrigiu a espera e reuniu os testes na mesma execução. A seção “C34 final” identifica as medições do pacote entregue.

## Origem e alcance da investigação

As medições de troca e de erros provocados são de um laboratório Android TV. Os ensaios usam um servidor local e segmentos numerados. A lógica de produção não recebe o número das cenas. Não houve carga no BestCine. A posição é relativa à janela da playlist. O tempo de espera até o avanço de áudio e vídeo e a quantidade de conteúdo repetido são medidas independentes.

A sessão real da C31 em 22/12/2026 continua sendo a referência de estabilidade na TCL. Com SporTV, BestCine e DNS Cloudflare, foram 1h28min27s assistidos, primeiro quadro em 1.714 ms, início em 1.990 ms, sem espera após o início, reabertura, HTTP 404, descarte ou interrupção de áudio. O último formato era AVC 1280 × 720 SDR com áudio AAC estéreo. As 3.769 respostas correspondem às 1.998 cargas de manifesto e 1.771 de mídia. O usuário não trocou a fonte nessa sessão. Ela não permite medir a latência de troca nem a recuperação de um 404.

## 1. Como surgiu o recuo de 5,7 s

No arquivo [trocas da C33](C33/validacao/trocas.csv), ordem CAAC, instalação 0, repetição 1 de `ab-delayed`, houve 3.021 ms até o avanço conjunto, −5.746 ms na posição e −5.704,46 ms na marca visual. O log de rede mostra o pedido dos trechos 56 a 71, seguido pelo bloco da outra fonte que agrupa os trechos 55 a 59. Um pedido registrado pelo servidor não prova que o leitor do aplicativo terminou de calcular o resumo dos bytes.

A troca saiu da posição 17.925 ms numa janela de 60.060 ms. Sem correspondência, a C33 conservou os 42.135 ms de atraso escolhidos. Na janela nova de 150.150 ms, isso leva a 108.015 ms. O gerador conhece a cena em 114.021 ms. A diferença de 6.006 ms entre os alvos é compatível com o recuo observado depois que a reprodução começou a avançar.

Reproduzi duas condições que impedem o reconhecimento da cena na C33. A leitura do primeiro segmento após uma busca pode começar antes da notificação de mudança de posição. A leitura do primeiro bloco do destino pode começar enquanto o manifesto ainda aguarda entrega na interface, além dos 100 ms tolerados pelo leitor. Os registros da ocorrência original não identificam qual condição ocorreu nem excluem outras causas.

Na C34, a busca manual para trás habilita o registro dos resumos antes de enviar o comando ao player. Ao receber uma troca com evidência da origem, a nova fonte observa o manifesto do Media3 antes de repassar a linha do tempo. Só a playlist realmente aplicada pode confirmar o destino. O aplicativo continua exigindo o mesmo conteúdo, vizinhança, margem segura, ausência de conflito de relógio e comando ainda válido. A leitura reaproveita os bytes normais do transporte, sem baixar o trecho outra vez ou guardar o vídeo. Não se faz correção tardia após a retomada.

### Contraprova com os dados originais

Extraí as [12 janelas da C33](C34/validacao/janelas-c33.csv) e reproduzi a ordem das leituras das duas versões com os mesmos arquivos TS. O teste controla a ordem dos eventos e chama os cálculos reais do aplicativo. Ele usa um player simulado. A tabela indica posições exatas aceitas sobre 12 casos por linha.

| Condição controlada | C33 | C34 |
|---|---:|---:|
| Entrega normal | 12 | 12 |
| Primeiro segmento lido antes do aviso de busca | 8 | 12 |
| Abertura do bloco antes da entrega da playlist à interface | 0 | 12 |
| Ambos os atrasos | 0 | 12 |
| Último byte do bloco alterado | 0 | 0 |
| Troca cancelada | 0 | 0 |

Na ocorrência de referência, a C34 identificou 114.021 ms nas quatro ordens válidas. Recusar dados alterados e cancelamentos é o resultado esperado. A reprodução controlada mostra a sensibilidade das versões à ordem dos eventos. As frequências da tabela não são estimativas de risco na TV. [Resultados completos](C34/validacao/replay.json).

## 2. Repetição de conteúdo ao trocar de serviço

As duas fontes sintéticas do controle sem vínculo publicam trechos de cerca de 3 e 15 s. O destino recomenda uma posição a cerca de 45 s do fim. A cena anterior fica muito próxima do último trecho publicado. Adiantar a posição automaticamente em 42 s pode perder conteúdo ou esgotar a reserva. A sequência HLS local, o horário editorial isolado e a taxa de transmissão não identificam a mesma cena em serviços diferentes.

A C34 acrescenta uma opção automática apenas quando o espectador acompanhava a posição ao vivo e a cena atual deixou de coincidir. Exige que os dois segmentos imediatamente anteriores apareçam na mesma ordem, com URLs completas únicas e durações compatíveis. Todas as demais correspondências precisam concordar. A C34 retoma no início do último segmento anterior conhecido, se esse ponto melhorar o início recomendado, ficar a até 9 s da posição de saída e houver margem de pelo menos duas durações-alvo mais 1,5 s no destino. Sem evidência, conserva a decisão anterior. A regra não prevalece sobre atraso manual nem uma correspondência exata. Descontinuidades, trechos ausentes, partes, faixas de bytes, chaves, inicialização separada ou relógios conflitantes invalidam essa nova opção.

A prova de vizinhança aqui usa os identificadores de recursos publicados e os tempos das playlists. Um provedor que reutiliza URLs entre versões de arquivos pode invalidar essa hipótese. O caso `ab-prior` acrescentado ao laboratório usa uma playlist que muda os endereços a partir do trecho 69. O controle histórico `joint-healthy` continua sem vínculo e foi mantido separadamente.

## 3. Segmento que continua retornando 404

Na C33, o caso persistente mostrou o mesmo trecho 70 ausente antes e depois de a playlist avançar. O primeiro erro fatal ocorreu em 46.722 ms. A nova lista em 48.748 ms ainda apontava ao trecho 70 como início recomendado. O segundo erro fatal veio em 49.126 ms. A tentativa em 54.186 ms tornou a requisitar esse trecho. A publicação disponível em 69.570 ms finalmente iniciou no trecho 75. A interrupção medida foi de 23.873 ms.

No protótipo de revisão `7058ab745`, a primeira espera de 2 s continuava disponível para um retorno rápido. Para um segundo 404 direto, sem instrução de espera ou resposta de cache, a C34 verifica se a playlist ao vivo avançou, se o mesmo objeto ainda é o início recomendado, se já existem sucessores contínuos e se o espectador não escolheu um atraso. Guarda uma impressão digital temporária da identidade do objeto no incidente. Para durações-alvo maiores que 5 e de até 15 s, a segunda espera pode chegar a uma duração-alvo. A terceira desconta esse acréscimo apenas se a falha se repetir no mesmo objeto e janela. A regra não acrescenta sondagens, não força a posição do player e mantém a prioridade do prazo do servidor.

Essa primeira estratégia tem um custo. Com duração-alvo de 15 s, se o objeto voltar 4 s após a segunda falha, a tentativa aos 5 s da C33 pode vencer a tentativa aos 15 s da C34 em 10 s. Quando o objeto continua ausente e o sucessor passa a ser o início recomendado em 11 s, a nova tentativa pode chegar 5 s antes da anterior. São contrafactuais sem custo de rede. Uma janela diferente ou outra falha conserva a espera integral correspondente. [Simulação e medições](C34/validacao/inicial/recuperacao.json).

## Primeira rodada com a C33 e o protótipo da C34

Os números até o título “C34 final” descrevem a primeira rodada. A revisão inicial não foi publicada.

A [execução inicial](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51192771744) instalou as versões em dispositivos Android TV virtuais, API 36, x86_64, FullDebug. A letra A indica a C33 e C indica a C34. As ordens ACCA e CAAC invertem a ordem inicial para reduzir o efeito de aquecimento e do dispositivo. Há três repetições por cenário e instalação. Comparei as 72 trocas em 36 [pares de medições](C34/validacao/inicial/diferencas.csv), preservando também as [amostras individuais](C34/validacao/inicial/trocas.csv). As estatísticas agregadas não substituem a validação na TCL ARM32.

| Cenário, 12 pares por linha | C33, mediana até áudio e vídeo | C34, mediana até áudio e vídeo | Mediana das diferenças pareadas | C34 mais lenta |
|---|---:|---:|---:|---:|
| Atraso manual | 1.586,5 ms | 1.483,5 ms | −88,5 ms | 4/12 |
| Trecho compartilhado | 1.399,5 ms | 1.316 ms | −116,5 ms | 4/12 |
| Sem vínculo | 1.299 ms | 1.211 ms | −13 ms | 5/12 |
| Todos | 1.404,5 ms | 1.309 ms | −89 ms | 13/36 |

A diferença pareada variou de −838 a +498 ms. A mediana foi −45,5 ms em ACCA e −123 ms em CAAC. O desvio absoluto mediano de 197,5 ms e a variação entre repetições da mesma versão pedem cautela. A diferença mediana no primeiro quadro foi de −4,5 ms nos 34 pares com esse dado e de −11 ms no relógio de áudio nos 35 disponíveis. Há 36 pares com avanço conjunto. A mediana da diferença nos picos de descarte e na quantidade de pedidos de segmento foi zero. Em 15 pares a C34 fez mais pedidos, com diferença máxima de dois. [Detalhes por etapa](C34/validacao/inicial/etapas.json).

### Posição e imagem

- Ambas as revisões reconheceram as 12 cenas com atraso manual sem pausa e as 12 com trecho compartilhado. Na C34 com atraso manual, a posição após a retomada variou de 0 a +766 ms e o marcador de +23 a +912 ms. O recuo de 5,7 s não apareceu nesse conjunto, inclusive na C33. O ensaio com eventos atrasados é a evidência de maior tolerância ao atraso dos avisos. Não se pode atribuir uma frequência nova ao problema com estes dados.
- Na primeira comparação com os dois trechos anteriores compartilhados, a C33 repetiu 42.644 ms e a C34 repetiu 3.729 ms. O marcador visual registrou 42.663 e 3.582 ms de repetição. O avanço conjunto levou 1.036 e 1.081 ms. O servidor recebeu 28 e 18 pedidos de segmento durante os ensaios completos. A C34 registrou a decisão `prior_pair`.
- Sem vínculo entre os serviços, as 12 trocas de cada versão mantiveram a posição recomendada pela fonte nova. O recuo mediano foi de 42.111,5 ms na C33 e de 42.088,5 ms na C34. Na direção oposta pode haver avanço de conteúdo. No controle longo de B para A foi de 36,6 e 38,5 s. [Posições e marcadores](C34/validacao/inicial/continuidade.json).
- Nos [controles prolongados](C34/validacao/inicial/prolongado.json), a C34 demorou mais nas seis trocas observadas. Os tempos foram de 1.927 a 3.157 ms, diante de 1.173 a 1.574 ms na C33. Esses controles ocorreram em máquinas diferentes, fora das ordens contrabalançadas, e cada caso teve uma única execução por versão. A diferença merece acompanhamento. O ganho na mediana dos 36 pares não permite afirmar que toda troca ficou mais rápida.

### Caso separado de pausa e retomada

Quando o espectador atrasou a transmissão, pausou, retomou e trocou de fonte, houve **5.868 ms de recuo na C33 e 5.890 ms na C34**. Os marcadores de imagem também recuaram, respectivamente 5.631 e 5.506 ms. Os dois registros mostram que o primeiro segmento solicitado depois da busca foi o 57. A fonte seguinte agrupou 55 a 59. Só as três últimas partes desse bloco tinham sido pedidas na origem após a busca.

Reproduzi as duas posições em cada versão com leitura completa de todos os segmentos solicitados. Começando no 57, as duas recusaram a correspondência. Com o segmento 56 já disponível, acertaram os alvos de 114.296 e 113.676 ms. A [contraprova local](C34/validacao/pausa.json) fornece o segmento 56 somente ao ensaio. O aplicativo não o solicita à parte. A regra que permite omitir um único intervalo do início do bloco continua em vigor. Quando a cena está no primeiro trecho conhecido e faltam dois trechos anteriores, a confirmação exige dados ausentes. Mantive a preferência de atraso do usuário nesse caso. O cenário com pausa deve ser medido separadamente na TCL.

### Recuperação no player

| Falha provocada | Maior intervalo C33 | Maior intervalo C34 | Mudanças de tentativa C33 → C34 |
|---|---:|---:|---:|
| 404 persistente | 23.683 ms | 18.669 ms | 3 → 2 |
| Lacuna permanente | 23.650 ms | 18.248 ms | 3 → 2 |
| Retorno com instrução de espera | 213 ms | 221 ms | 0 → 0 |
| Retorno no quarto pedido sem instrução | 2.815 ms | 3.149 ms | 1 → 1 |

Nos dois primeiros casos a C33 repetiu o pedido do trecho 70 após 5 s e recebeu o trecho 75 na tentativa seguinte. A C34 esperou 15 s após a segunda falha e recebeu o 75 já nessa tentativa. Os dois casos pouparam uma consulta ao trecho 70. A recuperação continua levando cerca de 18 s. O cenário com retorno no quarto pedido levou 334 ms a mais na C34. As duas versões usaram apenas a espera inicial de 2 s nesse cenário. O [quadro completo](C34/validacao/inicial/ab.csv) inclui também conteúdo sob demanda, atraso, pausa e comandos manuais.

O controle com 20 segmentos e sem atrasos injetados não teve esperas após o início nas duas versões. Com atraso imposto à playlist houve 3.371 e 1.788 ms de espera. Com atraso no corpo da resposta houve 4.087 e 3.542 ms. São observações isoladas. A linha do tempo de teste contém 120 segmentos, 8.632 marcadores de vídeo e sinais de áudio. A [verificação de qualidade](C34/validacao/inicial/qualidade.json) encontrou 10.980 amostras ativas, das quais 3.311 nos 36 pares. Todas indicaram entrada e renderizador em 1920 × 1080, velocidade 1,0. Essas medidas não comprovam qualidade visual, HDR, som ou sincronismo na televisão.

### Janela de observação incompleta

No teste longo `hole-exhausted`, a instrução de espera do servidor se esgota e a falha continua. O teste original da C34 terminou em 88.924 ms, apenas 18 ms após uma nova playlist e sem confirmação de retorno. O último avanço foi em 65.901 ms. Há pelo menos **23.023 ms** de interrupção sem desfecho observado. O valor de 677 ms em `worstGap` cobre apenas intervalos completos e não serve como medida da recuperação. A C33 teve uma interrupção completa de 23.680 ms. O objeto que falhou e o momento de injeção diferiram nas duas execuções.

Por isso, a [revisão de teste](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/4ebacf31f9e733b1180a0997fa3643d72c9df25a) estendeu a observação para 110 s e passou a exigir avanço depois do último erro e no fim do teste. Ela altera apenas testes instrumentados e sua automação. A revisão compilada do APK permaneceu a mesma. A [execução complementar](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51200239779) cobre o esgotamento da instrução, o retorno no quinto pedido e mais três trocas com dois segmentos anteriores em comum por versão.

### Por que descartei o primeiro APK

A [contraprova](C34/validacao/inicial/contraprova.json) mostrou duas retomadas após o esgotamento da instrução de espera. O intervalo foi de 23.880 e 24.107 ms na C33 e de 18.420 e 18.396 ms no protótipo. Em três trocas adicionais com os dois trechos anteriores em comum, o recuo ficou entre 41.989 e 42.498 ms na C33 e entre 3.144 e 3.637 ms no protótipo.

No cenário `hole-fifth`, o servidor devolveu erro nas quatro primeiras consultas ao mesmo trecho e o forneceria na quinta. A C33 fez o quinto pedido e voltou em 8.415 ms. O protótipo esperou e recebeu o sucessor, com 18.536 ms de interrupção. Os **10.121 ms adicionais** justificaram a revisão da estratégia antes da assinatura.

## C34 final

O commit `32223f1a7953a63cfab6dc95e96215c6529a0a36` conserva as oportunidades de retorno aos 2 e aos 5 s. Só muda a terceira espera se o mesmo objeto tiver falhado outra vez, depois de um avanço constatado da playlist e de uma nova tentativa na mesma janela, ainda no ponto de início recomendado. Nesse caso, desconta os 5 s já concedidos e espera 10 s em vez de 15. Se o mesmo ponto continuar indisponível na mesma janela, devolve os 5 s à quarta espera. A soma das quatro esperas nesse caminho é 52 s nas duas revisões. A quantidade máxima de tentativas e os prazos do servidor continuam valendo. Pausa, atraso manual, mudança de recurso, ausência de prova e resposta com instrução de espera não habilitam a redução.

A redistribuição não cobre todas as sequências possíveis. Se a publicação seguinte só aparecer entre 15 e 20 s após a segunda falha, com a mesma janela até então, a candidata pode chegar cedo demais e precisar da quarta tentativa. Na [simulação sem custo de transporte](C34/validacao/recuperacao.json) isso pode adiar em 30 s uma recuperação que a C33 obteria na terceira tentativa. A simulação ilustra o limite da estratégia. Nenhum ensaio com servidor sintético estabelece a frequência desse caso no BestCine.

### Resultados do pacote entregue

A [compilação 51204046817](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51204046817) e o [laboratório 51204075412](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51204075412) usam a mesma revisão final, com todas as 17 tarefas ativas do laboratório aprovadas na primeira execução. A C33 foi novamente instalada como controle. As duas versões usaram a mesma linha do tempo numerada. A C34 não altera as preferências de conexão, o DNS, a configuração de buffers, os decodificadores, a lógica de consultas aos add-ons, o CloudStream ou o MPV.

| Cenário | C33 | C34 final | Interpretação |
|---|---:|---:|---|
| Troca com atraso manual sem pausa | 12/12 | 12/12 | Cena confirmada, sem recuo nas amostras |
| Troca com referência direta | 12/12 | 12/12 | Cena confirmada |
| Pausar, retomar e trocar com atraso | 5.876 ms | 5.975 ms | Conteúdo repetido em um ensaio por versão |
| Dois trechos anteriores em comum | 42.245 a 42.743 ms | 3.087 a 3.653 ms | Faixa de repetição de conteúdo em quatro ensaios por versão |
| Sem referência entre fontes | 41.671,5 ms | 42.079,5 ms | Recuo mediano de 12 trocas |
| 404 persistente | 23.702 ms | 18.686 ms | Maior intervalo sem avanço conjunto |
| Lacuna permanente sem avanço inicial da janela | 24.150 ms | 23.725 ms | O critério de redução da espera não foi satisfeito na C34 |
| Erro persistente após o prazo indicado pelo servidor | 23.737 a 23.816 ms | 18.647 a 18.880 ms | Três ensaios por versão, todos com retorno confirmado |
| Objeto que volta no quinto pedido | 8.465 ms | 8.618 ms | As duas versões recuperaram o mesmo trecho no quinto pedido |
| Objeto que volta no quarto pedido sem instrução | 2.826 ms | 3.036 ms | Uma mudança de tentativa em cada versão |
| Retorno com instrução de espera | 242 ms | 345 ms | Nenhuma mudança de tentativa |

As [contraprovas de 110 segundos](C34/validacao/contraprova.json) mostram que a diferença de 10.121 ms no quinto pedido caiu para 153 ms nesta rodada. Para o erro persistente, a C34 usou 2, 5 e 10 s. Na lacuna sem avanço inicial da janela, conservou 2, 5 e 15 s. No primeiro caso houve sete respostas 404 na C34 contra seis na C33, com 13 e 14 pedidos de segmentos no total. As duas fizeram cinco pedidos ao objeto inicialmente ausente. Não se pode inferir redução universal do tráfego. [Eventos de recuperação](C34/validacao/recuperacao.json) e [19 cenários por versão](C34/validacao/ab.csv).

Nas quatro trocas com referência parcial, a nova decisão apareceu nos quatro registros da candidata. Os marcadores visuais confirmam o recuo menor, de 2.936 a 3.625 ms. A diferença custa tempo de troca nesses casos. A primeira levou 1.563 ms na C34 contra 1.153 ms na referência. As três adicionais levaram de 1.484 a 1.690 ms na C34 e de 1.389 a 1.524 ms na C33. Na troca com pausa, o marcador recuou 5.881 ms na C34. Sem referência, a direção inversa ainda pode saltar conteúdo. A troca de B para A avançou 36,2 s na C34 e 36,0 s na C33. [Posições e marcas](C34/validacao/continuidade.json) e [ensaios prolongados](C34/validacao/prolongado.json).

### Tempo das trocas e qualidade

| Avanço conjunto, 12 pares por cenário | Mediana C33 | Mediana C34 | Diferença mediana pareada | C34 mais lenta |
|---|---:|---:|---:|---:|
| Atraso manual sem pausa | 2.177 ms | 2.311,5 ms | +219,5 ms | 10/12 |
| Referência compartilhada | 2.163,5 ms | 1.902 ms | −111,5 ms | 3/12 |
| Sem vínculo | 1.763,5 ms | 1.943,5 ms | +22,5 ms | 7/12 |
| Total | 2.118,5 ms | 2.132 ms | +25 ms | 20/36 |

A diferença pareada variou de −940 a +1.095 ms, com desvio absoluto mediano de 221 ms. A mesma comparação deu −89 ms na primeira rodada, com as mesmas alterações de produção para reconhecimento da cena. A variação entre execuções e a dependência entre medidas do mesmo emulador impedem afirmar equivalência. Há um sinal de lentidão na troca manual com atraso nesta rodada. Os seis controles prolongados da C34 levaram de 713 a 1.046 ms e os da C33 de 919 a 1.311 ms. A inversão em relação ao protótipo reforça a necessidade de observar a TV. Nos 36 pares, a diferença mediana no pico de descarte foi de −2 e a de pedidos de segmentos foi zero. Há 30 pares completos no primeiro quadro e 31 no relógio de áudio. [Dados brutos de troca](C34/validacao/trocas.csv), [diferenças](C34/validacao/diferencas.csv) e [etapas](C34/validacao/etapas.json).

O cenário de 20 segmentos sem falha teve zero espera após o início nas duas versões. Quando houve atraso imposto à lista, as duas esperas somaram 4.822 ms na C33 e 4.975 ms na C34. Com atraso no corpo da resposta houve 4.034 e 3.922 ms. Os números do emulador não devem ser comparados diretamente com o tempo de abertura do SporTV físico.

Das [10.965 amostras ativas](C34/validacao/qualidade.json) do laboratório principal, 10.963 indicaram 1920 × 1080 na entrada e no renderizador. Todas indicaram velocidade 1,0. Duas amostras sem metadados de vídeo impediram a aprovação do critério estrito de cobertura completa. A análise descritiva manteve as lacunas. Uma ocorreu 63 ms antes do erro em `hole-fourth` na C34, outra 24 ms antes em `hole-gap` na C33. As amostras anterior e seguinte e os 72 quadros de origem do segmento 69 indicaram 1080p. O tamanho exibido naqueles dois instantes permanece desconhecido. [Conferência independente das amostras](C34/validacao/amostras.json).

### Cobertura e preservação

- O Actions registrou 4.190 aprovações FullDebug e 799 na seleção FullRelease. O teste externo de taxa de quadros com URL de debrid ficou ignorado no FullDebug. Nenhuma falha nos XMLs. Os 4.175 e 784 testes aprovados da C33 continuam presentes por classe e nome, com 15 novos em cada variante. [Cobertura](C34/validacao/cobertura.json) e [resultados](C34/validacao/results.json).
- Os testes instrumentados somaram 92 aprovações. As seis combinações de política de conexão e DNS passaram pelas 24 etapas de instalação, atualização, reabertura e reinicialização. Conferi as preferências dos três perfis, dados de retomada, histórico, favoritos, isolamento, permissões, controles e buffers. Essa prova usa FullDebug em x86_64.
- Foram verificadas [23 capturas](C34/validacao/interface.json), oito controles de cabeçalho e três escalas de animação. O [contraste medido do botão de introdução](C34/validacao/contraste.json) foi 19,262 para 1 nas duas revisões.

## Publicação verificada

[Baixar o APK FullRelease ARM32 da C34](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-34/NuvioTV-Plus-TCL-P755-Candidato-34.apk) · [Pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-34)

| Campo | Valor |
|---|---|
| Pacote | `com.nuvioplus.tv.tclp755` |
| Versão | `1.2.0-beta.4-tcl-c34` · código 1119 |
| Arquitetura | Apenas `armeabi-v7a` |
| Revisão compilada | `32223f1a7953a63cfab6dc95e96215c6529a0a36` |
| Tamanho | 72.724.977 bytes |
| SHA-256 do APK público | `35923bb4be8fc331479d645a5edbb047cffcaf27bb1543c3a3b1fa1b9062c4d3` |

A [assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51211302815) ocorreu no GitHub Actions com `tcl-signing-v3` e ambiente `tcl-p755-signing`. Os esquemas v2 e v3 foram verificados com o mesmo certificado da C33. As 28 bibliotecas nativas são idênticas às da C33. Conferi 1.100 entradas de conteúdo antes e depois de assinar. O [envio pelo Actions](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51211562775) incluiu um único APK. O arquivo do rascunho e o novo download pelo endereço público coincidiram byte por byte com o assinado. O APK do primeiro ensaio não foi distribuído. A tag da C34 aponta para o código compilado e o relatório segue em commit de documentação na mesma branch.

[Recibo](C34/validacao/recibo.json) · [Confirmação do download](C34/validacao/publicacao.json) · [20 artefatos finais](C34/validacao/artefatos.tsv) · [Recontagem dos pares](C34/validacao/independente.csv) · [Roteiro para reproduzir](C34/validacao/README.md)

## Testes na TCL P755

1. Termine a sessão de teste da C33 e guarde seus registros. Instale a C34 sobre ela sem limpar os dados. Confira perfis, retomada, favoritos, DNS, permissão de conexão e filtros.
2. Para comparar com a C31, assista ao SporTV pelo BestCine por cerca de 90 minutos sem trocar de fonte, com Cloudflare e a mesma autorização. Registre tempo até o primeiro quadro, início, esperas, 404, reaberturas, descartes, interrupções de áudio e percepção de sincronia.
3. Em sessões separadas, faça a mesma troca em três condições. Primeiro ao vivo, depois com atraso de cerca de 30 s e por fim com pausa e retomada antes de trocar. Anote em cada uma quanto tempo ficou sem avanço e quanto conteúdo repetiu ou pulou. Um relógio do jogo ou uma fala ajuda a distinguir os dois efeitos.
4. Se ocorrer falha, use **Marcar problema** e guarde o log avançado e o diagnóstico da tentativa. Evite provocar indisponibilidade no serviço real. A aceitação pelo provedor, a saída audiovisual física e a estabilidade prolongada ainda dependem de observação na TV.
