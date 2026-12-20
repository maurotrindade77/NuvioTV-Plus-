# Matrizes de laboratório

O dispositivo de teste foi Android TV API 36 x86_64 em runner temporário, pacote com.nuviodebug.com, FullDebug, aceleração virtual e áudio sem saída física. Cada par usa mídia sintética e a árvore do controle distribuído com os mesmos instrumentos de comparação. Em [instalações](instalacoes.csv) estão SHA dos pacotes instalados e códigos. A = 1108 com consumo ativo, B = 1108 pausado, C = 1109 ativo, D = 1109 pausado na rodada integrada. Cada célula deve ser interpretada com a ordem, o cenário e o host. O conjunto de testes antigos e as calibrações não têm a mesma convenção.

## Retorno espontâneo de VOD

No [ensaio com corpo parcial](lenta.csv), a transmissão de um segmento em partes foi retomada sem troca nos quatro casos. No segundo estímulo, pacotes nulos de MPEG-TS mantiveram a conexão sem alimentar imagem e som. Na faixa de 18 a 20,5 s de buffering residual, o monitor existiu em 0 de 20 observações nas sessões A e B e em 20 de 20 nas sessões C e D. Cada linha é uma sessão, com amostras repetidas. Nos quatro casos a imagem e o contador de áudio avançaram na mesma tentativa após cerca de 22 s de espera, sem procurar outro link. O retorno espontâneo também funcionava no controle. A melhoria demonstrada é manter o acompanhamento do incidente. O esgotamento sem callback e a proteção antes da parada foram exercitados com relógio virtual.

Na [espera prolongada](escolha.csv), o atraso entre bloqueio e retorno ficou entre 52,739 e 53,054 s. A C23 não exibiu a nova escolha. Na C24, aos 18 s de estagnação havia aviso e aos 47,5 s o botão de aguardar estava em foco. Com coleta ativa, o centro do direcional dispensou o diálogo e preservou a espera. Com coleta pausada, o diálogo saiu sozinho quando a reprodução voltou. Quatro sessões com o mesmo player, uma injeção, sem consulta e avanço sustentado. Há somente uma execução por ação. A carga de vídeo desse laboratório é HLS de duração finita. A fronteira do extrator progressivo foi exercitada separadamente.

Em [vod.csv](vod.csv) há 180 resultados de roteiros de filme e série, 15 por configuração em três rodadas. Incluem conexão simples, paralela e cache, falha transitória e persistente, resposta tardia, ordem inversa, pausa, busca e saída. Todos indicaram savedObserved. Um roteiro que seleciona outra fonte testa o comando. Não prova que o sistema tenha feito a troca por conta própria. Em [intervalos](intervalos.csv) foram seis sequências de sete respostas. Aceitas as condições válidas de redirecionamento, corpo integral e parcial correto. Recusadas faixa errada, negativa, externa ao recurso e arquivo substituído. Nos pares de seek foram duas requisições por ensaio e medianas de 6.113 ms na via sem leitura direta e 6.124 ms na direta para A e C. Sem benefício para mudar o padrão.

## Abertura e conectividade

As seis ordens produziram 1.296 aberturas. Cada primeira fria é a primeira da condição no processo. As demais frias refazem o caminho de rede com processo já aquecido. A coluna de som registra a primeira atividade interna de áudio. Ver [métricas completas](metricas.csv), inclusive 302, reúso, disputa por cliente compartilhado e dispersão.

| Medianas em ms, quadro / áudio | n por edição | A | C | B | D |
|---|---:|---:|---:|---:|---:|
| Primeira fria | 6 | 496 / 717 | 556,5 / 817,5 | 581,5 / 1.046,5 | 631,5 / 994,5 |
| Demais frias | 54 | 222 / 471,5 | 211 / 468 | 207 / 472 | 205,5 / 452 |
| Quentes | 60 | 186 / 437 | 166,5 / 402,5 | 158 / 406,5 | 176 / 400,5 |
| Fria com redirecionamento | 60 | 282,5 / 519,5 | 263 / 490,5 | 249 / 482 | 272 / 471,5 |

Houve uma abertura inicial extrema de 2.152 / 3.047 ms na C24 pausada, primeira posição da sexta ordem, com DNS de 168 ms. O teste aquecido imediatamente seguinte ficou em 289 / 619 ms. A primeira posição de outra ordem com a mesma edição ficou em 829 / 1.320 ms. As medianas iniciais de vídeo da candidata são maiores em ambos os modos. Não houve aumento consistente nas demais aberturas. Não foi demonstrada aceleração. Não se pode excluir um custo na abertura inicial.

Na [grade DNS](dns.csv) foram 48 observações integradas em 16 processos. Para sistema padrão, sistema personalizado, Cloudflare padrão e Cloudflare personalizado, respectivamente, as medianas do primeiro quadro foram 267, 288,5, 253 e 204 ms. As do DNS foram 40, 40, 42 e 41 ms. A rota foi direta e não loopback. O proxy do cliente registrou null para o sistema e DIRECT para Cloudflare. Servidor e resolução controlados simulam latência. As três repetições por processo não são redes independentes. Sem alteração de resolvedor, proxy, limites ou padrões.

## 404, janela e posição

[Transiente inicial](transitorio.csv) teve uma reabertura por configuração. Os segmentos eram diferentes e o avanço dos contadores ainda podia pertencer à reserva anterior. No [controle fixado no segmento 6](segmento6.csv), houve 16 injeções, quatro por configuração. Todos os 16 casos mudaram de tentativa uma vez e mostraram avanço posterior, sem consulta ao add-on. O instante da injeção foi inferior a cinco segundos. A lacuna mediana entre amostras com avanço simultâneo foi 2.871 ms para A, 2.720,5 para C, 2.610,5 para B e 2.709,5 para D. A direção da diferença muda com a série. O controle exige pelo menos 5 s de reprodução e 15 s desde a injeção. Não mede saída física.

Na [matriz de borda](janela.csv) foram 16 casos de buffering e 16 com erro 1002. Quatro por configuração de cada tipo, inclusive duas perturbações próximas. Os 32 registros indicam a mesma instância e 7/7 amostras de atividade. No [ensaio de estagnação](incidentes.csv), 48 condições longas por versão, os totais de reaberturas foram iguais para cada classe. Nas 18 origens paradas por edição houve uma por caso. Na lista antiga, duas por caso. Em proxy, descontinuidade e PTS regravados, uma por caso. Nenhuma nos cenários de atraso e segmento do ensaio de estagnação. Nove fins de evento por versão terminaram sem reabrir. As três origens permanentemente paradas de cada edição tiveram três reaberturas cada sem imagem que ultrapassasse a anterior. Não contar como sucessos.

Ver [retornos](retornos.csv) e [imagens](imagem.csv) por tentativa, inclusive as que não tiveram captura, e [validação dos marcadores](marcadores.csv). A amostragem do gerador identificou as trocas de imagem, áudio e repetição com PTS regulares nos dois pontos. A sessão instrumentada não tem uma saída de áudio capturada que permita quantificar o sincronismo. Oscilações de IDs e lacunas entre capturas não permitem afirmar que cada quadro intermediário foi exibido.

### 404 após 15 minutos

O primeiro par foi adverso. Mesmo arquivo 00319.ts, erro aos 901,148 e 901,357 s. O controle estava a 8,446 s da extremidade e a candidata a 36,825 s. Houve diferença de 3,462 s de conteúdo no controle e 33,283 s na C24 entre a última imagem e a primeira nova. O intervalo de parede foi de 2,736 s e 2,516 s. A posição já divergia antes da falha. A diferença não é explicada por um atraso de 30 s para reabrir.

A [contraprova](atraso-protocolo.md) pareou por máquina. Ver [todas as linhas](atraso.csv). Na ordem AC, mesmo 00318.ts, com distância de 53,661 / 53,621 s da extremidade, a diferença dos IDs foi 51,301 / 54,304 s. Na ordem CA, com cerca de 58 / 59 s de distância, a diferença foi de 57,182 / 60,227 s para A / C. Nesse par a travessia da janela mudou o número do segmento, 316 e 315. A posição relativa ficou negativa em parte da observação. O último ponto calculável antes da falha pode anteceder a última imagem. No controle com atraso deliberado de 30,030 s, a C23 mostrou 33,450 e 36,453 s de diferença. A candidata mostrou 36,203 e 36,161 s. O controle sem o atraso mostrou de 3,128 a 6,340 s nas quatro sessões.

O risco existe nas duas versões. Uma reabertura que escolhe o ponto padrão da janela móvel pode reencontrar a transmissão muito depois da cena interrompida. A C24 apresentou cerca de um segmento adicional de diferença nos dois pares tardios, resultado que exige cautela. No par AC as primeiras imagens foram os IDs 24.120 e 24.192, em fronteiras distintas de publicação. No par CA a primeira imagem foi o ID 24.120 em ambos, depois de interromper em segmentos diferentes. A série com atraso deliberado não reproduziu piora consistente sob os mesmos estímulos. Não há evidência de ganho no live. O tamanho do salto varia com a defasagem prévia e a fronteira cruzada. O risco residual inclui omissão evitável, inclusive de conteúdo ainda na janela. O arquivo seguinte nem sempre continua disponível na abertura. Não foi ativada correção de posição pela duração relativa.

## Desempenho e continuidade

[Blocos em 180p](blocos.csv) têm oito observações por configuração em quatro ordens de ida e volta. [Diferenças pareadas](pares.csv) usam a mesma máquina e o mesmo sentido. O tempo de processo em ms/s e a PSS mediana em KiB foram 124,919 / 390.092,25 em A e 130,908 / 390.839,25 em C. Em B e D foram 126,215 / 390.483,25 e 123,007 / 390.445. Diferenças de medianas de CPU +5,989 e −3,208 ms/s. Medianas das diferenças pareadas +3,443 e −1,251 ms/s. Os sinais de inspeção de 10,309 ms/s e 2.048 KiB entre medianas não foram excedidos. Nenhuma interrupção nos 32 blocos.

As quatro sessões de cerca de 61 minutos em 180p, uma por código e modo, tiveram zero tempo interrompido. CPU de A/C em máquinas distintas 73,112 / 98,473 ms/s e B/D 89,217 / 83,988 ms/s. A diferença no primeiro par excede o sinal de inspeção. Os blocos pareados não confirmaram a mesma magnitude. Houve 0, 1, 0 e 2 descartes respectivamente. Os 48 testes de pressão incluem atraso adaptativo longo com interrupções de 3,030 a 3,483 s nas duas versões. A CPU inclui emulador, aplicativo, gerador no processo e medição. Não há base para atribuir a variação ao histórico de consumo.

[Microensaio JVM](custo-resumo.csv) em memória, 24 pares por tamanho. Custo adicional mediano por leitura de 5,907 ns em 188 bytes, 52,193 ns em 4.096 bytes e 272,519 ns em 32.768 bytes. O custo inclui a execução da cadeia em memória. Não se aplica diretamente a ARM32 nem a HLS.

### 1080p

Ver [série temporal](hd.csv), [resumo](hd-resumo.csv), [tentativas e avanço](duracao.csv), [comandos](comandos.csv), [eventos](relogio.csv) e [paradas sem pausas deliberadas](interrupcoes.csv). Os comandos de pausa e retorno ocorreram no começo, meio e fim da sessão. No filme o roteiro ainda retrocede 1,6 s por comando manual. As sessões exigem vídeo 1920×1080, áudio selecionado, velocidade 1 e identidade do player. Os contadores podem reiniciar na mesma instância. No live, o avanço da posição relativa não mede o tempo assistido.

| Sessão | CPU ms/s | PSS mediana KiB | Tendência KiB | GC | Descartes por min | Tentativas |
|---|---:|---:|---:|---:|---:|---:|
| Filme original A | 104,087 | 400.493 | −350,5 | 118 | 0,080 | 1 |
| Filme original C | 71,091 | 400.017 | +410,5 | 117 | 71,991 | 1 |
| Live original A | 103,375 | 393.224 | +2.905 | 61 | 0,194 | 1 |
| Live original C | 77,242 | 397.001 | +5.454 | 57 | 4,853 | 2 |
| Live AC, A | 89,261 | 396.031 | +4.504 | 56 | 80,564 | 3 |
| Live AC, C | 86,604 | 396.535 | +5.156,5 | 56 | 95,120 | 3 |
| Live CA, A | 155,596 | 393.126 | +3.793 | 63 | 0,113 | 1 |
| Live CA, C | 158,412 | 391.570 | +4.384 | 64 | 0 | 1 |

A primeira live de 62 min perdeu posição relativa até cruzar o começo da janela na C24. No novo par AC ambas sofreram dois erros 1002, 1,935 paradas/h, 1.310 ms parados no controle e 911 ms na candidata. No par CA nenhuma teve erro ou parada automática. A variação entre ambientes supera a diferença dentro dos pares. Menor tempo de CPU pode coincidir com descarte maior. A tendência de PSS da live merece acompanhamento em dispositivo real. A mediana de despacho para a thread principal variou de 1 a 6 ms e o máximo chegou a 196 ms nas lives. Não se demonstrou que o fork tenha reduzido CPU ou que o hardware vá manter o sincronismo.

O filme teve 13 e 12.062 descartes, respectivamente. O controle completou 9.720,093 s de observação, enquanto a candidata precisou de 10.052,921 s para passar de 9.600 s de posição. Há disparidade desde o primeiro minuto. O limite de sucesso do ensaio não garante reprodução em tempo real. Nas sessões originais a amostragem de isPlaying é esparsa e a contagem exata de pausas involuntárias curtas é desconhecida.

## Navegação e atualização

O [roteiro de navegação](navegacao.csv) abriu e fechou as estatísticas com continuidade. Não houve consulta, sondagem, visita nem troca adicional ao navegar antes da confirmação. Cada uma das oito configurações de seletores, com dois tamanhos de tela, duas escalas e dois sentidos de escrita, gerou 21 capturas dos três painéis. A suíte confirmou 168 PNGs. Em 720p ampliado, a lista pode exibir parcialmente um cartão fora de foco ao manter o selecionado em tela. Nomes longos continuam sujeitos a truncamento. Não houve redesign. Os testes preservam ordem dos add-ons, navegação, filtros, foco, itens repetidos e respostas tardias. A sensação de uso e a legibilidade a distância dependem da TV.

A [migração](migracao.csv) combina BLOCK, ASK e ALLOW com coleta ativa e pausada em seis instalações novas por rodada. Cada rodada contém seed 1108, atualização 1109, reabertura e reinício do emulador. O controle e a candidata de teste têm identidade de depuração compatível. Contas e três perfis sintéticos, dados compartilhados e isolados, favoritos, Recentes, histórico, retomadas, complementos, preferências, permissões, DNS, buffer, atalhos, consumo e diagnósticos foram exercitados. Foram preservados dez itens e 11.000 bytes nas amostras de histórico e o modo selecionado. Não corresponde à instalação física de APKs assinados sobre dados pessoais.

### Contraprova do salto por ID e sequência

A tabela [ancoras.csv](ancoras.csv) calcula sem aplicar busca o primeiro quadro ainda anunciado após o ID anterior, no eixo conhecido do gerador. Usa a resposta de playlist observada mais próxima da troca de tentativa, depois da falha e até a primeira captura nova. O destino padrão previsto em cada playlist de 20 segmentos começa no índice 17, com 72 quadros por segmento. Em seis falhas tardias a primeira imagem ficou entre zero e quatro quadros desse destino.

Nos quatro retornos das ordens AC e CA, o erro de previsão foi **zero quadros**. A posição da primeira imagem foi exatamente 51,051 s à frente da primeira cena anunciada naquele manifesto para as duas versões. Estimativa de conteúdo antes da janela, em A/C, 0,209 / 3,212 s no par AC e 6,089 / 9,134 s no par CA. A porção adicional prevista pelo reposicionamento padrão foi idêntica nos quatro casos. Isso explica a diferença aparente de um segmento entre as edições sem uma regra diferente de destino. No primeiro par de máquinas distintas, os dois trechos seguintes ainda estavam anunciados. A porção adicional estimada foi 3,420 / 33,242 s. A estimação pressupõe validade dos trechos a partir da lista usada no cálculo e está sujeita a erro de amostragem, decodificação e atraso de publicação. Na fonte real a validade dos segmentos é desconhecida. O cálculo não autoriza uma busca no aplicativo.

### Contraprova do filme

Na rodada [vodclock](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50655043374), repetiu-se em hosts pareados o trecho inicial em que a diferença já era grande aos 906 s. Duração de 18 min por edição e por máquina. A ordem AC deu 2 e 3 descartes, CPU de 104,667 e 95,472 ms/s. Na ordem CA foram 20 e 32 descartes, CPU de 110,850 e 114,362 ms/s na ordem de execução. Uma tentativa por sessão, nenhuma parada involuntária observada, 16 coletas de lixo e formato 1920×1080 em todas. A maior diferença de PSS mediana entre as edições no mesmo par foi de 1.930 KiB. A divergência de milhares de descartes não voltou a ocorrer. A repetição não separa completamente carga da máquina, desempenho dos codecs e escalonamento do emulador. Não substitui o resultado de 162 minutos, nem demonstra equivalência física.

A [contraprova de tela](sporTV.md) é importante para interpretar a primeira série de 404. Os testes com o relógio normal do Android recuperaram vídeo após reconstrução. A ausência de imagem com o agendador de testes do Compose não deve ser atribuída diretamente ao aplicativo.
