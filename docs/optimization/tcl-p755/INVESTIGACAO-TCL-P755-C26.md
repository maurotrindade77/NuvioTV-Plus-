# NuvioTV Plus TCL P755 • Investigação para a C26

**Estado da investigação** — há dois caminhos promissores, ainda experimentais. A C25 continua sendo a versão distribuída. Os testes abaixo preservam os parâmetros de reprodução do aplicativo e mantêm o projeto Mobile intacto.

## Recomendação

1. Para um 404 que se repete, usar o tempo que ainda resta de reprodução para verificar se o mesmo trecho reapareceu. Uma lista atualizada pode continuar anunciando mídia inexistente. Se houver uma cópia alternativa, exigir autorização e uma referência independente do conteúdo antes de aceitá-la.
2. Na troca manual ao vivo, confirmar qual foi a última cena apresentada e se a nova fonte tem mídia suficiente depois dela. Só então efetivar o corte. Perto do ao vivo, localizar a imagem correta sem verificar a próxima carga pode trocar uma repetição por uma parada.
3. Manter o caminho de recuperação atual quando as evidências forem insuficientes. Avisar quando a nova fonte exigir uma retomada em outro ponto. Se a origem antiga ainda puder tocar, respeitar o comando mais recente do usuário enquanto se prepara a nova fonte. Não corrigir a diferença com um salto fixo, aumento geral do buffer ou redução forçada da qualidade.

As medições de campo anteriores, do SporTV pelo BestCine na C23 R2, mostram dois 404, erro 2004 e reabertura. Não registram uma segunda resposta imediata do mesmo trecho. Assim, não demonstram que as falhas eram persistentes nem que a origem teria uma cópia alternativa. Não foram recebidos resultados físicos da C25 nesta etapa.

## 1. Em que momento ainda existe uma oportunidade de recuperar o trecho?

Base de produção [C25, revisão 15b5a2ed3](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/15b5a2ed375a53c57e42431166d5c1747e0976ef). Reanalisei os [pedidos e as imagens do Android TV emulado](C25/dados/eventos.csv) e a [rodada intermediária](C25/dados/intermediaria/eventos.csv). O segmento do ensaio persistente continuava anunciado. Na C25 publicada, estes foram os tempos relativos ao início do caso sintético.

| Tempo | Evento | Reserva observada |
|---:|---|---:|
| 32,388 s | 404 do bloco iniciado no clipe 70 | 14,725 s |
| 33,149 s | Segundo pedido da mesma mídia | 13,943 s |
| 33,504 s | Segundo 404 | 13,555 s |
| 33,513 s | Media3 registra a falha da carga | 13,469 s |
| 38,199 s | A playlist avança e ainda inclui o bloco 70 | 8,804 s |
| 46,862 s | Erro 2004, com o buffer esgotado | 0 s |

A nova lista apareceu 4,695 s depois do segundo 404 e 8,663 s antes do erro fatal. Na rodada intermediária da C25, o intervalo da lista ao erro foi 8,923 s. [Análise temporal em CSV](C26/dados/historico.csv). A nova lista é um sinal para conferir o trecho. A origem continuou respondendo 404 neste ensaio.

Há duas camadas de recuperação. [HlsSegmentRepair](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsSegmentRepair.kt) e [HlsRepairDataSource](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsRepairDataSource.kt) tratam a primeira resposta elegível dentro da abertura da carga de uma variante única. Quando existe outra trilha HLS disponível, a [política usada pelo player](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerMediaSourceFactory.kt) já pode pedir a exclusão da variante com erro. Essa escolha não garante que outra trilha tenha o mesmo conteúdo, resolução ou áudio. O reparo local não deve competir com o Media3.

A C25 já tinha encerrado aquela carga quando a lista avançou. Uma implementação futura precisaria manter a oportunidade de reparo na própria carga com prazo e cancelamento, recebendo o sinal do atualizador de playlists. Falta comprovar no Android que o atualizador continua independente durante a espera. Não há justificativa para disparar nova preparação do player ou outro carregador em paralelo. Após a reserva acabar, ocorreram mais três respostas 404, duas delas quase simultâneas. Não há identificação suficiente para atribuir os dois pedidos a um mesmo mecanismo. A leitura de cabeçalhos de segmento para corrigir SPS/PPS exige uma lista finalizada, ausente nesse canal sintético.

## 2. HTTP real no servidor local, mídia controlada

Repeti a [bancada de rotas](C26/dados/rotas.csv) e a [bancada de atualização da playlist](C26/dados/playlist.csv) em uma pasta nova. As decisões, contagens, quantidades de bytes e resultados de identificação coincidiram. As [repetições](C26/dados/repeticao) não aumentam a diversidade dos cenários. Os dois grupos têm 63 e 11 casos, respectivamente. Os [85 testes de regressão](C26/dados/jvm.csv) passaram.

A primeira carga e a repetição de 750 ms usam o cliente da C25. A reserva, os comandos e a publicação são controlados pela bancada. A extensão experimental usa HTTP de loopback isolado. O evento de atualização é agendado por uma tarefa independente do teste. As restrições de permissão, edição e variante são entradas simuladas. A classe `Probe` do ensaio anterior chama o método real do AAR HLS com dependências de teste. `fatal_carga` indica a decisão terminal daquela carga simulada. Não conta quantas vezes um player Android reiniciaria.

| Situação | O que foi verificado |
|---|---|
| Origem saudável ou 404 que a C25 já recupera | Controle e ensaio terminaram com os mesmos bytes e, respectivamente, um ou dois pedidos à origem. Nenhum pedido à alternativa. |
| 404 duplo com cópia equivalente conhecida | No controle, 0/3 cargas completas. Com uma consulta adicional, 3/3 cargas completas, ao vivo, filme e série. Aproximadamente 0,76–0,83 s no servidor local. |
| Ausência nas duas rotas | 0/3 recuperados. Um pedido adicional em cada tentativa experimental. |
| Outra cena ou outra faixa de áudio | As três cenas incorretas e o caso com imagem correta e som de outro momento foram rejeitados antes da entrega. |
| Pausa e cancelamento em trânsito | Três pausas impediram o envio à alternativa. Em três interrupções com o corpo iniciado, a bancada leu 188 bytes por caso e entregou zero ao consumidor. |
| Lista atualizada, origem voltou a publicar | Um bloco H.264/AAC de 1.253.020 bytes recuperado em 5,860 s e 5,861 s nas duas rodadas. |
| Lista atualizada, bloco inacessível | Outro 404 tanto na ausência persistente como quando a publicação veio tarde demais para a única tentativa. |
| Lista atualizada, mesma URL, conteúdo trocado | A origem devolveu HTTP 200 com cena errada. A comparação externa com o original detectou a diferença. A lista e a resposta isoladas não bastam. |

Na simulação de lista, a referência temporal de 5,811 s veio da C25, do primeiro 404 à nova lista. Os casos curtos usam 1,5 s para testar as condições de veto. Não se propõe dormir por nenhum desses intervalos no aplicativo. Quando a lista não avançou ou mudou a identidade do objeto, a época de descontinuidade, a validade ou a reserva, a consulta extra foi bloqueada. O experimento de lista é específico do canal ao vivo. Um VOD com lista encerrada não deve ficar esperando atualização.

**O que a alternativa comprovou.** Antes do erro, o gerador conhecia o SHA-256 do trecho correto e uma rota permitida. Essa condição é artificial. Um host semelhante, URL assinada nova, o mesmo título ou um hash fornecido apenas pela resposta substituta não bastam. Nesta bancada foram testadas duas propostas separadamente. Elas não autorizam dois pedidos extras consecutivos. Uma candidata deve usar um orçamento único, com no máximo uma tentativa extra após os dois 404, só diante de evidência nova, além de invalidar a tentativa em mudanças de comando, rede, autorização, perfil, faixa, playlist e fonte. Preservar `Retry-After` e as regras de origem e redirecionamento. Sem caminho equivalente identificado, a carga segue a política atual.

A [decodificação independente](C26/dados/decodificacao.csv) confirmou 360 quadros consecutivos e cinco tons identificadores por trecho recuperado. Na contraprova de som, os quadros eram os esperados mas o áudio vinha de 15,015 s antes. Os bytes válidos não foram transcodificados. Não se avaliou sincronismo físico, áudio multicanal, HDR ou Dolby na TV.

**Limite de memória.** O experimento reserva o corpo inteiro antes de aceitar uma cópia. O limite de 2 MiB comporta somente cerca de 1,12 Mbit/s em segmentos de 15,015 s, somando áudio, vídeo e contêiner. O programa de teste tem baixa complexidade. Um fluxo real em alta qualidade pode exceder o limite. Há cópias temporárias adicionais na bancada. Não se recomenda aumentar o limite geral, reduzir a qualidade, persistir respostas `no-store` ou iniciar outro decodificador. Um teste de produção precisaria medir pico de memória do processo ARM32 e garantir descarte seguro de respostas parciais.

## 3. Localizar a mesma cena em fontes ao vivo

O [código da C25](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsSourceHandoff.kt) reconhece um mesmo segmento com vizinho compatível ou tenta preservar o ponto ao vivo ou o atraso. Duas janelas podem terminar em momentos diferentes. No teste da C25, uma tinha 60,060 s com blocos de 3,003 s e a outra 150,150 s com blocos de 15,015 s. A segunda reunia cinco trechos da primeira em um único GET. Mesmo programa, URLs e tamanhos diferentes. A transferência de atraso acertou a distância até a borda, mas ainda repetiu conteúdo.

Na troca saudável, o ponto padrão de B era 105,105 s dentro da janela, ou 45,045 s antes do fim. O relógio do gerador situou a cena de A em 147,106 s de B. A diferença de 42,001 s entre as posições é próxima do recuo de 41,875 s entre as imagens amostradas. No caso com atraso manual, a busca para 105,388 s de B preservou os 44,762 s de atraso da posição pendente em A, mas a cena equivalente estava em 111,356 s. As bordas de A e B correspondiam aos tempos 216,216 s e 210,210 s do programa. Só a defasagem dessas bordas já era de 6,006 s. O deslocamento real varia conforme a publicação dos blocos e não deve virar uma correção fixa.

### Conferência independente por áudio e vídeo

Recuperei a mídia do [Actions da C25](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50673377763) e validei o ZIP e os arquivos individuais. A bancada usou pacotes comprimidos extraídos pelo FFprobe. O algoritmo compara 36 quadros anteriores e 24 posteriores ao corte, já disponíveis na reserva de origem, com a sequência da fonte de destino. Exige ocorrência única, áudio AAC coincidente na mesma região e deslocamentos de áudio e vídeo compatíveis. Os nomes de arquivos, IDs de sequência, horário absoluto de transporte e os marcadores visuais não são entradas do localizador. Os marcadores decodificados verificam o resultado. Para reconstruir os dois cortes históricos, o último marcador observado indica onde terminar a amostra de origem.

| Medida na gravação sintética da C25 | Ponto ao vivo | Com atraso manual |
|---|---:|---:|
| Última imagem amostrada na origem | 4.964 | 4.109 |
| Primeira imagem amostrada no destino | 3.960 | 3.960 |
| Recuo entre os marcadores | 41,875 s | 6,215 s |
| Próxima imagem localizada na bancada | 4.965 | 4.110 |
| Quadros de pré-decodificação a ocultar neste grupo de imagens | 69 | 6 |
| Mídia após o corte até a borda publicada | 3,128 s | 38,789 s |

Ver [cortes](C26/dados/cortes.csv), [junção](C26/dados/juncao.csv), [varredura](C26/dados/varredura.csv) e [contraprovas](C26/dados/contraprovas.csv). A junção das listas de pacotes preservou os conteúdos comprimidos e PTS de áudio e vídeo nas duas reconstruções. A varredura acertou os 1.021 pontos internos com contexto suficiente da mesma sequência sintética. Não são 1.021 canais, casos independentes ou trocas reais. Os marcadores antigos precedem o comando em 237 e 135 ms. O próprio relógio do controlador divergiu em 84 e −5 ms da referência usada para o próximo quadro. Para a TV, será preciso usar o último quadro efetivamente apresentado e a saída de áudio correspondente. A instrumentação não garante precisão de quadro em um dispositivo físico.

Em 14 controles, o localizador aceitou a mesma mídia com PTS reescrito e agrupamentos diferentes. Recusou cena ambígua, região ausente, som divergente, defasagem artificial de áudio de 100 ms, mudança de resolução simulada e corte na área de sobreposição. Recusou também a mesma cena recodificada, um falso negativo deliberadamente conservador. Uma edição idêntica durante a comparação e diferente 30 quadros depois foi aceita. Essa contraprova mostra por que é preciso restringir o uso a apresentações equivalentes do mesmo canal. Uma coincidência curta não garante o restante do programa.

### O que ocorreria com a reserva

Na troca próxima do ao vivo, o bloco correto só começou a ser solicitado em 8,427 s, depois da primeira leitura de imagem da nova fonte em 8,166 s. O próximo GET ocorreu em 15,472 s. Com os horários antigos e custo igual de preparo dos blocos, a espera entre pedidos foi 7,045 s. Restariam 3,128 s após o corte, deixando **3,917 s sem cobertura**. Esta é uma projeção com pedidos mantidos nos horários registrados. Não representa a duração de uma parada medida na TV. A diferença bruta de 4,178 s no arquivo de cortes usa a primeira imagem da fonte B, quando o bloco correto ainda não havia sido solicitado.

Se a fonte A só consumisse o material já carregado, sua última reserva estimada terminaria em 16,331 s. Haveria 859 ms até o esgotamento quando o novo pedido de B começou. Com 750 ms de custo sobrariam apenas 109 ms, com 1.000 ms faltariam 141 ms. Para o usuário acompanhando com atraso, os 38,789 s disponíveis cobririam o intervalo simulado nos seis custos avaliados. [Doze projeções](C26/dados/reserva.csv) e [modelo interativo local](C26/C26-reserva.html). No GitHub, baixe o HTML para usar o controle.

A bancada inspecionou três blocos de destino, com 3.779.364 bytes somados. Transferência completa duplicada, captura contínua da tela e decodificação paralela seriam caras na TV. Os números de CPU no CSV são do processo local de análise, apenas para a procura com dados já extraídos. Não estimam a CPU ou memória da P755.

### Como testar a próxima implementação

- Preferir uma referência comum de conteúdo com comprovação independente. Se houver relógio de programa, verificar vários marcos e descontinuidades. A contagem `MEDIA-SEQUENCE` é local à playlist. Reutilizar a URL sozinha não identifica a cena.
- Reaproveitar dados já recebidos pelo player. Testar a correspondência em modo de observação primeiro, sem interferir no som ou na imagem. A comparação por bytes só serve para codificações iguais. Não ler mídia protegida nem persistir identificadores derivados de conteúdo real.
- Recalcular o alvo à medida que a fonte anterior avança. Comparar a reserva do destino com a próxima atualização, a duração esperada de transferência, a preparação e a velocidade. Não congelar a imagem para esperar um ponto que ainda não chegou. Não descartar a fonte funcional antes de comprovar a viabilidade da troca, respeitando o cancelamento do usuário.
- No corte, preparar desde o quadro de referência anterior e só apresentar o primeiro quadro ainda não visto. Conservar a fronteira do pacote de áudio, trilhas, legendas e sincronismo. Verificar que o ponto padrão do novo player não aparece por um instante antes da busca. Se não houver correspondência, evitar adivinhar e explicitar a opção de seguir no ponto próprio da fonte selecionada.

## 4. Contraprova no Android TV emulado

O [GitHub Actions 50694476526](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50694476526) concluiu os [quatro trabalhos](C26/android/display-jobs.json) com sucesso. Conferi os [hashes dos dois arquivos](C26/android/artefatos.json), as [instalações](C26/android/instalacoes.csv) e a igualdade dos manifestos de integridade da mídia sintética. Comparei C24 `3e5788fae` e C25 `688ae6916`, com o mesmo código de reprodução da C25 distribuída `15b5a2ed3` no segundo caso. Usei FullDebug x86_64, API 36. Cada lado executou seis casos, uma troca saudável de 26 s e cinco casos de 179 s. O sucesso do teste indica que a coleta terminou, mesmo quando o player registrou falhas.

O [teste de reprodução](../../../app/src/androidTest/java/com/nuvio/tv/ui/screens/player/C24SportTest.kt) usa a política de produção e um servidor local com o mesmo programa em duas janelas, A com 20 segmentos de 3,003 s e B com 10 de 15,015 s. Os blocos ficam disponíveis em momentos diferentes. Em `joint-default` o teste remove a posição pendente e em `joint-aligned` fornece o ponto temporal conhecido pelo gerador. Esse último é um experimento com informação privilegiada. O localizador da seção 3 só foi executado fora do player.

### O que o espectador voltaria a ver

A medida é a posição da primeira imagem amostrada a partir dos 5 s após o comando, relativa à última imagem amostrada antes da troca. Valores negativos representam retorno a uma cena anterior. A primeira imagem após a troca pode ser substituída por uma busca, por isso os [dados de cenas](C26/android/cenas.csv) incluem também as leituras iniciais, de 3, 10 e 15 s. Uma diferença positiva de 3 s após 5 s de relógio por si só não significa perda de 3 s de conteúdo.

| Condição | C24 aos 5 s | C25 aos 5 s | Erros fatais C24 / C25 no caso inteiro |
|---|---:|---:|---:|
| Troca saudável | −93,468 s | −38,038 s | 0 / 0 |
| Troca normal e dois 404 transitórios | −93,427 s | −38,247 s | 2 / 0 |
| Ponto padrão da nova fonte e dois 404 | −37,955 s | −38,080 s | 2 / 0 |
| Ponto do gerador e dois 404 | +2,669 s | +3,086 s | 2 / 1 |
| Sem troca e dois 404 transitórios | — | — | 2 / 0 |
| Sem troca e dois segmentos persistentemente ausentes | — | — | 5 / 5 |

Na troca normal com falhas transitórias, a imagem ultrapassou o último marcador da origem em 89,221 s na C24 e em 43,816 s na C25. As falhas vieram **depois** do recuo inicial, que também ocorreu sem erros HTTP. Na C25, havia 38,177 s e 38,323 s de reserva quando ocorreram os dois 404. O player voltou a pedir cada segmento em 788 e 802 ms e ambos foram servidos. Há evidência de duas falhas distintas de continuidade, uma na troca de janela e outra na indisponibilidade prolongada da mídia.

### Por que o alinhamento forçado foi reprovado

1. A C25 recebeu como alvo 147,103 s em uma janela de 150,150 s. A primeira imagem observada no destino foi a 4.967, três quadros ou 125 ms depois da imagem 4.964 na origem. O intervalo entre o comando e essa primeira amostra foi 1,815 s.
2. O player entrou em espera por dados em 12,248 s, com 102 ms de reserva, e voltou a tocar em 15,547 s. Foram **3,299 s em buffering**. O próximo pedido de mídia só começou em 15,415 s.
3. Em 45,825 s, o primeiro 404 encontrou 144 ms de reserva. O erro 2004 chegou 26 ms depois. Na reabertura, a imagem passou de 5.758 a 5.040, um retorno de **29,947 s** entre marcadores separados por 2,388 s de relógio.
4. No segundo 404, em 123,319 s, a reserva era de 30,328 s. A nova requisição veio 764 ms depois e obteve o bloco.

A melhora da primeira imagem não compensou a parada e a repetição posteriores. O tempo medido em espera e a projeção da seção 3 pertencem a execuções diferentes. A proximidade dos valores não valida o modelo para outros servidores.

### O que persistiu após o segundo pedido

Nos [cenários persistentes](C26/android/cenarios.csv), cada versão fez 21 pedidos de mídia e teve cinco mudanças de tentativa e cinco eventos fatais. O servidor registrou seis respostas 404 na C24 e oito na C25. O maior intervalo entre amostras com avanço conjunto dos contadores de áudio e vídeo foi de 24,309 s e 24,401 s, respectivamente. Esse indicador inclui períodos de reinicialização e não mede diretamente a duração de um congelamento da tela.

No [detalhe dos pedidos](C26/android/segmentos.csv) da C25, os blocos 70 e 95 ainda apareciam em atualizações posteriores à segunda resposta 404 do servidor, com reservas de 8,490 s e 8,921 s. Os dois continuaram indisponíveis. No bloco 95 o servidor atrasou as respostas em 9,855 s. O cliente já tinha encerrado a carga em 106,068 s quando o servidor registrou o segundo 404 em 112,910 s. É importante distinguir o registro da origem do que o cliente recebeu. As colunas de próximo pedido, atualização e próximo erro indicam ordem temporal. Elas não atribuem causalidade.

Nas [transições observadas](C26/android/transicoes.csv) da C25, os marcadores avançaram 15,182 s e 15,265 s em intervalos reais de 24,275 s e 8,485 s. Os saltos de conteúdo entre amostras são mensuráveis. A amostragem impede quantificar com precisão quantos quadros o usuário perdeu. Os [eventos extraídos](C26/android/eventos.csv) incluem as imagens e os estados para inspeção. Os tempos nas tabelas estão em milissegundos e os identificadores de imagem correspondem a 24.000/1.001 quadros por segundo.

**Decisão para a C26.** Manter o reparo transitório da C25. O primeiro ensaio de troca deve medir a correspondência e a reserva sem mudar o ponto do usuário, começando pelas trocas com atraso manual e sobreposição verificável. O teste de 404 deve separar publicação tardia, resposta atrasada e ausência definitiva. Repetir com ambos os mecanismos juntos, interrupção do usuário e troca inversa. Exigir menos conteúdo repetido ou perdido sem novos erros, esperas, divergências de áudio ou prejuízo de qualidade. A C25 registrou 1920×1080 nas amostras em reprodução. A C24 também teve uma leitura de formato indisponível na condição alinhada. A rodada não avaliou o hardware ARM32 da P755. Nenhum experimento desta investigação foi ativado ou publicado como APK.

## 5. Evidências, reprodução e próximos testes físicos

A [pasta C26](C26) contém o código dos ensaios, o modelo interativo e as tabelas. A mídia sintética e os relatórios históricos foram tratados como entradas do laboratório. Nenhuma credencial ou URL de canal real é necessária.

Na raiz da árvore do repositório, em um ambiente de build Android com JDK 17, Bash, Python 3.11+, NumPy, FFmpeg, FFprobe, libx264 e fontes DejaVu, use um diretório de saída que ainda não exista.

```sh
bash docs/optimization/tcl-p755/C26/lab/reproduzir.sh /tmp/teste-c26
```

Sem segundo argumento, o script gera mídia sintética de 360 s. Para obter os mesmos bytes, forneça como segundo argumento o ZIP `timeline` do Actions 50673377763, artefato 17384789589, enquanto disponível. O script verifica o hash do ZIP e o manifesto interno de integridade. A mídia regenerada pode ter bytes diferentes conforme o codificador. A primeira rodada e a repetição publicadas aqui usam o ZIP verificado. Para consultar o relatório após mudanças de produção, use a revisão de documentação deste estudo, que ainda tem o código da C25.

O arquivo [emulador.py](C26/lab/emulador.py) recebe um diretório com os ZIPs `display-tcl-display-A.zip` e `display-tcl-display-C.zip` e um diretório de saída. O script verifica as revisões das instalações, a API, a ABI, o resultado da instrumentação e a igualdade das linhas do tempo sintéticas. Os resumos e eventos de interesse permanecem no repositório mesmo depois da expiração dos artefatos.

**Na TCL P755**, os dados que mais ajudam são horário, fonte e canal, se houve troca, pausa ou busca, última cena antes da troca e primeira depois, comportamento do som e tempo até voltar ao conteúdo anterior. Se disponíveis, incluir reserva, tipo e código do erro, eventos `hls_segment_404`, atualização da playlist, tentativa e primeiro quadro após o erro. Em `scheduled`, o tempo representa a margem disponível, e em `received`, `unavailable` ou `cancelled` representa a duração da tentativa. O aparecimento do evento não identifica por si só a causa na origem. Remover contas, cookies, tokens e endereços assinados antes de compartilhar.

**Referências técnicas** — [HLS, identificação de sequência e sincronização entre variantes](https://www.rfc-editor.org/rfc/rfc8216.html#section-6.3.2), [atualização de playlists](https://www.rfc-editor.org/rfc/rfc8216.html#section-6.3.4), [semântica do HTTP 404](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.5.5) e [janela ao vivo do Media3](https://developer.android.com/media/media3/exoplayer/live-streaming).
