# SporTV e BestCine na C23 R2

## Evidência física

A transcrição da P755, recebida durante a C24, confirma recorrência na C23 R2 informada pelo usuário. O Media3 registrou dois 404 de segmento seguidos de 2004 e reabertura da mesma fonte em uma sessão. O histórico parcial não contém requisições, gravação das cenas ou som da saída. O tempo zero é o do diagnóstico ao vivo. O medidor de consumo tem outra referência. Os dois registros não são duas sessões independentes. Ver [campo.py](campo.py) e [dados](sport-campo.csv).

Na troca confirmada em 226,041 s, a janela de cerca de 60 s com 20 segmentos deu lugar a uma de 150 s com 10 segmentos. A segunda tentativa começou em 227,892 s. Aos 229,638 s houve READY em 105 s com 5 s de reserva. Em seguida há busca, cancelamento da carga 162 e BUFFERING em 47,569 s, sem reserva, aos 229,665 s. O player voltou a READY em 1,940 s e o relógio de áudio avançou 216 ms depois. Os 57,431 s entre posições não medem repetição de conteúdo. Faltam o início da janela, a posição exata na primeira fonte no instante da seleção e um marcador comum. A primeira falha de segmento só foi observada 138,328 s após a confirmação.

| Intervalo em ms | 2 → 3 | 3 → 4 |
|---|---:|---:|
| Conclusão de manifesto até 404 | 50.614 | 13.697 |
| Duração da carga com 404 | 357 | 353 |
| Reserva medida | 14.637 | 14.636 |
| 404 até fatal 2004 | 14.577 | 14.583 |
| Diferença aritmética da reserva e do intervalo | 60 | 53 |
| Fatal até reabertura | 2.022 | 2.018 |
| Reabertura até primeiro quadro | 4.665 | 4.430 |
| Fatal até quadro | 6.687 | 6.448 |
| Fatal até relógio de áudio | 6.920 | 6.677 |
| Quadro até relógio de áudio | 233 | 229 |

Os 404 ficaram separados por 66,641 s. A reserva chegou a zero no erro fatal. A diferença residual de 60/53 ms é compatível com amostragem. O carregador falhou enquanto ainda havia material para tocar. A evidência contradiz uma espera deliberada de 14,6 s do coordenador. O intervalo de aproximadamente 2 s está depois do fatal. Os relógios indicam atividade interna e não permitem calcular o sincronismo da saída. O último quadro inicial precede a saída por 12,608 s. A marca OUTPUT 10492 CONTINUITY_UNKNOWN não prova que a cena foi preservada.

As sequências 7129→7130 e 7133→7134 avançaram antes do esgotamento. Os IDs 182 e 195 identificam tarefas. Sem uma chave de recurso e uma linha temporal comum não se sabe se o objeto ainda estava anunciado ou se estava acessível. Manifestos que voltaram a carregar refutam um bloqueio contínuo da playlist como explicação suficiente. CDN, remoção antecipada, cache negativo, redirecionamento, autorização, falhas transitórias e atraso da janela ainda exigem discriminação. Nada nessa sequência identifica o autor do 404.

## Rastreamento de código

- No [Plus da C23](https://github.com/maurotrindade77/NuvioTV-Plus-/blob/2dd8dd5699ff5ed7f3dd9b85ef04e98368ecb0b2/app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerRuntimeControllerStreams.kt#L1041-L1103), uma troca sem retomada de renovação lê a posição em ms, libera a mídia antiga e grava a posição positiva na nova sessão. No [READY](https://github.com/maurotrindade77/NuvioTV-Plus-/blob/2dd8dd5699ff5ed7f3dd9b85ef04e98368ecb0b2/app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerRuntimeControllerInitialization.kt#L1498-L1511), a posição pendente gera seekTo. A observação da playlist em 1261–1264 registra a sequência, sem convertê-la em origem temporal. A posição da retomada de fallback pode prevalecer. Troca manual, renovação do link e reabertura da mesma fonte são caminhos diferentes.
- O [oficial beta.8](https://github.com/NuvioMedia/NuvioTV/blob/e52632387e4f3895beaa46cecb34d7741fa301d8/app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerRuntimeControllerStreams.kt#L997-L1054) também copia a posição, com seek no READY em PlayerRuntimeControllerInitialization.kt 1441–1442. O ancestral 7f7af4cce já fazia isso em 998/1054 e 1400–1401. Isso refuta a hipótese de uma inovação exclusiva do fork. Não prova equivalência entre APKs instalados.
- [Política de carga](https://github.com/maurotrindade77/NuvioTV-Plus-/blob/2dd8dd5699ff5ed7f3dd9b85ef04e98368ecb0b2/app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerMediaSourceFactory.kt#L1369-L1426) e [beta.8](https://github.com/NuvioMedia/NuvioTV/blob/e52632387e4f3895beaa46cecb34d7741fa301d8/app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerMediaSourceFactory.kt#L1366-L1419) preferem uma faixa HLS alternativa elegível no 404 de mídia. O 404 sem solução recebe TIME_UNSET no cálculo de repetição. Uma troca de URI pode refletir outra rota para os mesmos bytes. A alternativa de User-Agent para 403/428 não explica uma recuperação de 404.
- No [coordenador](https://github.com/maurotrindade77/NuvioTV-Plus-/blob/2dd8dd5699ff5ed7f3dd9b85ef04e98368ecb0b2/app/src/main/java/com/nuvio/tv/ui/screens/player/PlaybackSourceRenewal.kt#L242-L277) do Plus o fatal elegível pode reabrir a mídia primeiro. Na primeira falha de segmento a consulta não é obrigatória. Falhas subsequentes, mudança de rede, credenciais e tipo de recurso mudam a decisão. A nova tentativa pode usar a mesma instância do ExoPlayer. PlaybackAttemptHistory.kt 315–324 abre um novo registro. O oficial tem caminhos próprios de tratamento de erro, inclusive seleção de fallback. Não se deve inferir que o oficial teria feito a mesma reabertura na P755.

## Contraprova das janelas no Android TV

O [ensaio](sport-protocolo.md) usa os mesmos pacotes em segmentos de 3,003 s e grupos de cinco segmentos. As duas playlists móveis têm 60,060 s e 150,150 s. O gerador conhece o ID temporal absoluto. O aplicativo recebe mídia normal. O cálculo do instante na nova fonte corresponde à posição antiga mais a diferença entre as origens das duas janelas na linha do tempo sintética. Essa informação não estava disponível na transcrição da P755. A sequência de um grupo de cinco não é identificador universal.

| Troca no emulador | Posição enviada no primeiro READY | Ponto equivalente no gerador | Consequência possível |
|---|---:|---:|---|
| Curta → longa na C23 | 51.112 ms | 147.208 ms | 96.096 ms antes da marca equivalente |
| Curta → longa na C24 | 51.167 ms | 147.247 ms | 96.080 ms antes da marca equivalente |
| Longa → curta na C23 | 111.332 ms | 15.236 ms | pedido além do comprimento da janela |
| Longa → curta na C24 | 111.092 ms | 14.977 ms | pedido além do comprimento da janela |
| Curta → longa com atraso deliberado na C24 | 15.387 ms | 111.483 ms | copiar milissegundos também perde a intenção de atraso |
| Curta → longa com defasagem de origem na C24 | 51.184 ms | 177.310 ms | a cena anterior ainda não está na janela |

Os [destinos](sport-destinos.csv) vêm de proposta, posição pendente e evento de descontinuidade. No caso curto → longo, o padrão inicial de 105.105 ms foi substituído por posição relativa. Há risco real de retrocesso no eixo do programa e de busca além do fim no sentido oposto. A medição confirma a transferência. Não quantifica tempo de repetição percebido pelo espectador. O evento de busca não prova que o vídeo tenha chegado à posição solicitada. No retorno A→B→A, a posição equivalente pode já ser negativa. A intervenção que omite a busca ignora o atraso deliberado. A alternativa alinhada exigiu uma âncora conhecida apenas pelo gerador. Os testes incluem pedido explícito de 65 s e troca desalinhada. Nenhuma dessas alternativas entrou na C24.

## 404 com reserva e avanço da playlist

Resultados de [sport-falhas.csv](sport-falhas.csv) para duas respostas transitórias em sequência sem troca. Tempos em ms. O instante inicial é a emissão da resposta pelo servidor. A tarefa do cliente é registrada em separado. A captura de imagem usou PixelCopy. O contador de áudio não mede a chegada do som ao alto-falante.

| Caso | Reserva no servidor | Reserva no erro da tarefa | 404 até 2004 | Fatal até tentativa observada | Fatal até imagem amostrada | Fatal até avanço nos dois contadores |
|---|---:|---:|---:|---:|---:|---:|
| C23 1 | 14.684 | 14.602 | 14.487 | 2.075 | 2.242 | 2.242 |
| C23 2 | 14.669 | 14.557 | 14.430 | 2.059 | 2.385 | 2.385 |
| C24 1 | 29.641 | 29.604 | 30.995 | 2.081 | 2.371 | 2.371 |
| C24 2 | 14.742 | 14.470 | 14.985 | 2.110 | 2.509 | 2.509 |

O intervalo real foi 62,563 s na C23 e 64,527 s na C24. O alvo de 66,641 s do campo e a reserva de 14,6 s não foram reproduzidos exatamente. Para controlar a reserva a fixture retardou a resposta. As cargas duraram de 2,223 a 9,115 s, contra cerca de 0,35 s na P755. A primeira ocorrência da C24 teve aproximadamente o dobro da reserva. Mesmo assim, nas quatro ocorrências o 2004 coincidiu com reserva esgotada. O trecho ainda constava na janela controlada ao responder 404. Os quatro intervalos entre IDs amostrados corresponderam a 125–209 ms de conteúdo, com tempo de parede de 2,311–2,725 s. A última captura útil de cada sessão chegou cerca de 55 s e 52 s depois da segunda retomada, respectivamente. A amostragem não exclui repetição ou omissão curta.

| Estímulo adicional | C23 | C24 | Interpretação |
|---|---|---|---|
| Saudável direto | 8 pedidos de mídia, 0 fatais | 8, 0 | A abertura direta não exigiu troca. |
| Timeout de lista isolado | 1 erro, 0 fatais | 1 erro, 0 fatais | Um atraso de manifesto recuperável não basta para explicar o sintoma. |
| Timeout e duas respostas transitórias | 3 erros, 2 fatais | 3 erros, 2 fatais | Também houve dois fatais sem timeout. As duas respostas ficaram mais próximas que na TV. |
| Trecho persistentemente ausente | 5 respostas 404, 4 fatais | 5 respostas 404, 4 fatais | Sem confirmação visual de recuperação sustentada. |
| Uma rota defeituosa | 4 mudanças de rota, 2 fatais | 4 mudanças de rota, 2 fatais | A alternativa anunciada não evitou todos os erros. Contagem de rota não mede resolução. |
| Ambas as rotas afetadas | 8 respostas 404, 4 fatais | 9 respostas 404, 4 fatais | Sem confirmação de retorno de vídeo. |
| Troca e falhas programadas no fim da janela | 0 injeções | 0 injeções | O pedido chegou depois do prazo da injeção. Resultado inválido para avaliar as falhas. |

[Resultados por sessão](sport-ensaios.csv), [eventos](sport-eventos.csv) e [imagens por tentativa](sport-retornos.csv) permitem separar erros do carregador, comandos e reconstruções. A coluna worstGap considera somente lacunas fechadas por avanço posterior. Se o avanço cessa, consultar last e measured. Os resultados com falha aberta até o fim foram mantidos. O servidor registra a posição disponível no instante da requisição, a variante sintética e a distância ao fim da playlist. A renovação do link pelo add-on não é pré-requisito para este padrão de falha. Essas medidas não identificam a entrega do BestCine.

## Uma repetição dentro do carregador

Cópia de teste do caminho HLS na C24, com a configuração de mídia reinstalada antes do início dos defeitos. Três condições com o mesmo gerador, uma realização por condição. A política de carga da beta.8 foi isolada sob outro nome em C24Beta8Policy.kt. O restante do controlador é do Plus. Após reconstrução volta a valer o caminho normal do aplicativo. Em particular isso não equivale a testar o coordenador oficial nem o APK da TV.

| Condição | Fatais com 404 transitório | Mudanças de tentativa | Maior lacuna de avanço de ambos os contadores | Fatais com ausência persistente |
|---|---:|---:|---:|---:|
| Política normal | 2 | 2 | 2.762 ms | 4 |
| Carregador beta.8 | 2 | 2 | 2.824 ms | 4 |
| Uma repetição elegível após 750 ms | 0 | 0 | 262 ms | 4 |

A repetição ocorreu duas vezes, uma por recurso transitório, com reservas de 14.649 e 14.722 ms na emissão dos erros. Na ausência persistente ela acrescentou uma requisição sem eliminar os fatais. Em [três contraprovas de comando](sport-comandos.csv), não foi observado novo GET do mesmo trecho após a troca ou a saída, mas houve um depois da pausa. A decisão de repetir já tinha sido tomada antes do comando. Essa falha de cancelamento e a variação da janela impedem ativação. Não foi criado outro responsável por recuperação, nem modificado o tratamento de 404 da candidata.

## Vínculo de vídeo

Na [série de superfície](vinculo.csv), cada versão exibiu vídeo na abertura saudável. Depois da troca, a View estava visível e a superfície era válida, mas o player da View era diferente do player ativo. No terceiro player de cada uma das duas repetições de 404 com cache simulado, tanto a C23 como a C24 mantiveram formato indicado 1080p e áudio avançando, sem quadros renderizados. A experiência X recriou o nó AndroidView pela identidade de PlayerView. O sintoma permaneceu nas duas repetições. Isso refuta a hipótese de que apenas a chave do nó resolva a reconstrução. Não há evidência de que o SporTV físico tenha ficado sem imagem após as reaberturas. O relato inclui novo quadro nas duas.

## Contraprova decisiva de interface e ensaio combinado

A [rodada joint](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50655137239) passou a injetar o 404 em um pedido efetivo depois da troca, em vez de expirar a injeção antes do pedido. Duas injeções em cada condição afetada. As cópias descartáveis Y (referência observável pelo Compose) e Z (referência observável e chave da View) também apresentaram áudio sem vídeo na montagem inicial. O resultado motivou a inspeção do relógio dos testes.

**O diagnóstico de falha de superfície do aplicativo não se sustenta.** A regra de teste do Compose avançava a interface durante a montagem, mas o laço de observação de mídia não garantia a recomposição após trocar o player. Na [repetição com o relógio normal do Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50657822940), sem mudar o aplicativo, a View acompanhou o player. Nos dois ciclos de 404 com cache simulado por versão, o terceiro player renderizou 1.220 e 1.209 quadros na C23, 1.211 e 1.195 na C24. As amostras do terceiro player apontaram para a instância correta em 96/96 e 96/96 na C23 e em 98/98 e 97/97 na C24. As trocas saudáveis exibiram vídeo em ambas. Dar precedência às linhas display-A e display-C em [vinculo.csv](vinculo.csv) e às medições visuais dessas instalações. A, C, X, Y e Z das montagens anteriores ficam registradas como evidência do limite de instrumentação.

### Mesmo programa com mudança de janela

Na série display, o ID da primeira imagem pôde ser o da posição padrão antes da busca pendente. Conferir também as [imagens aos 3, 5 e 10 segundos](sport-cenas.csv). Na troca saudável, aos 3 s a cena estava aproximadamente 95,387 s antes da última imagem do controle e 95,262 s antes na candidata. Confirmou-se uma repetição visual na mídia numerada, sem qualquer 404. Ela não é uma estimativa de repetição no SporTV da TV.

| Troca e duas injeções | Diferença de conteúdo aos 5 s da troca A / C | Primeiro retorno após fatal A / C, diferença de conteúdo | Decisão |
|---|---|---|---|
| Produção | −93,093 / −93,302 s | +60,143 / +60,227 s | Risco confirmado de recuo na troca e avanço na reabertura, comum às duas versões. |
| Abrir no padrão da fonte | −37,829 / −38,163 s | +0,209 / +0,167 s | Ainda repete uma parte longa. Pode apagar uma defasagem desejada. |
| Âncora fornecida pelo gerador | +1,293 / +1,668 s | −29,947 / −29,947 s | Aproxima a cena antes da falha, mas deixa a primeira reserva em 152 / 136 ms e o primeiro retorno retrocede. |

Os pares da tabela são realizações diferentes, sem controle perfeito da reserva de entrada. No caminho de produção, o roteiro confirma a troca e o aplicativo realiza as duas reaberturas automáticas. Foram 26 / 25 pedidos de mídia, com dois erros fatais em cada versão. As reservas diante dos 404 foram 49.698 / 30.589 ms na C23 e 49.748 / 30.435 ms na C24. Os intervalos foram 81.994 e 81.961 ms. O atraso de resposta programado de 355 ms produziu tarefas de 369–381 ms. Há cerca de 21 s de observação após a segunda retomada. Os tempos de reserva e o espaçamento não são os mesmos do aparelho. Os caminhos alternativos também sofreram dois fatais. Alterar o destino não eliminou os 404. Não há evidência de que a troca gere o erro HTTP real.

### Mesma fonte com 404 e sem troca

Na repetição display, a série single aplicou os erros aos clipes 70 e 90 com reservas de 14.631 e 14.634 ms em A e de 14.597 e 14.596 ms em C. O espaçamento foi de 62,649 e 62,391 s. Nas quatro ocorrências o 2004 veio com zero de reserva, 14,423–14,462 s após a resposta. A imagem voltou 2,349–2,543 s após o fatal e continuou a avançar por aproximadamente 69 s após o segundo retorno. No caso persistente, cinco mudanças de tentativa por edição. Três tentativas intermediárias por edição ficaram sem imagem amostrada. Nas duas que voltaram, os IDs saltaram cerca de 15,182–15,474 s. Não houve comprovação de som por alto-falante.

O 404 reproduziu o padrão de esgotamento nas duas versões sem troca de fonte. O recuo ocorreu sem qualquer falha de rede. São fenômenos separáveis. Permanência na playlist sintética não garante entrega pela CDN real. Tratar uma URI como uma qualidade ou conceder acesso a outras origens não é uma solução comprovada. A opção local e as alterações de janela e superfície ficaram fora da candidata. Na TV, verificar os três primeiros minutos após uma troca, duas falhas próximas e uma sessão completa com a mesma referência de programa, sem comandos automáticos de reposicionamento.
