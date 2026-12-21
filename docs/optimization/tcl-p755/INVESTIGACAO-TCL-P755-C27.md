# NuvioTV Plus para TCL P755 • Investigação para a C27

> Este estudo foi feito antes da implementação. Consulte o [relatório da C27 publicada](RELATORIO-TCL-P755-C27.md) para ver os resultados finais e baixar o APK verificado.

**Resultado de engenharia.** A C26 continua sendo a versão de distribuição. O estudo separou três mecanismos distintos e avaliou as mudanças em cópias de teste. Não houve publicação, assinatura nem alteração no aplicativo de produção ou no projeto Mobile.

| Sintoma | O que se conseguiu medir | Decisão |
|---|---|---|
| Reinício depois do 404 persistente | Um único bloco gerou três erros fatais. A lista continuava a apontar para ele. | Preservar a reserva e procurar evidência nova antes de reabrir o mesmo objeto. Não inventar lacunas. |
| Repetição de cerca de 42 s | A distância entre a cena e o ponto padrão de B explica o desvio. O controle reproduziu o problema sem erro HTTP. | Exigir identidade verificável e margem para continuar. Não forçar o ponto na borda da janela. |
| Imagem anterior durante a troca | A tela chegou a exibir uma imagem anterior antes de uma retomada correta. Sob transferência lenta, houve também cena repetida em movimento. | Medir o vídeo após a ativação. A cobertura visual isolada falhou no teste. |

**Prioridade para a C27.** Nas seis trocas lentas de controle sem indicação de início, o player preservou o atraso em relação ao fim da janela e repetiu entre 5,172 s e 5,968 s de conteúdo. A mesma mídia permitiu confirmar a cena correta quando os bytes chegaram a tempo. A espera experimental ajudou em algumas transferências, mas falhou em outras e não eliminou o problema visual. As variantes permanecem restritas ao laboratório.

**Escopo.** As conclusões combinam registros de teste da C26, servidor HTTP local, leitura dos blocos TS originais, execução JVM e Android TV emulado. As transferências de fonte testadas são ao vivo. A nova evidência de VOD se limita ao tratamento HTTP na bancada. Nenhum teste novo foi feito na TCL P755 física ou com os canais comerciais do usuário.

## 1. Do 404 à reabertura

### O incidente já registrado na C26

Reanalisei os [eventos de 96 s da configuração final](C26/validacao/data/repair/eventos.csv) e o [controle de 179 s de uma revisão intermediária](C26/validacao/data/display/eventos.csv). O segundo antecede o ajuste da ordem de carregamento da C26 e não foi somado à execução final. O cenário persistente não envolve troca manual. O mesmo bloco permaneceu indisponível enquanto sua URL continuava publicada.

| Evento do segmento 70 | Relógio do teste de 96 s | Reserva medida |
|---|---:|---:|
| Primeiro 404 | 31,953 s | 14,699 s |
| Segundo 404 | 33,074 s | 13,573 s |
| O manifesto avançou e o mesmo bloco continuou anunciado | 38,159 s | 8,463 s |
| O último pedido terminou em 404 | 38,581 s | 8,056 s |
| O Media3 encerrou a carga | 38,608 s | 8,026 s |
| Primeiro erro 2004 | 46,485 s | 0 |
| O novo pedido voltou ao segmento 70 | 48,541 s | 0 |
| Outra preparação solicitou o segmento 70 novamente | 54,132 s | 0 |
| O ponto padrão passou ao segmento 75 | 69,704 s | 0 |
| Voltaram a avançar áudio e vídeo | 70,546 s | — |

Os três erros fatais pertencem ao mesmo incidente. Os GETs após esses erros vieram 2,056 s, 5,226 s e 15,210 s depois de cada falha. As duas primeiras reaberturas voltaram ao objeto recusado. O terceiro retorno ocorreu quando a janela já tinha avançado. O player levou 24,061 s entre o primeiro erro fatal e a próxima confirmação de progresso conjunto. Havia 8,026 s de reserva ao terminar a carga e a reprodução ainda durou 7,877 s. Uma intervenção que destruísse o player no primeiro 404 sacrificaria mídia que continuava utilizável.

O controle de 179 s também mostrou o segmento 70 em três falhas fatais e o segmento 95 em duas. Na execução curta, o último pedido do segmento 95 estava pendente no encerramento. A resposta do servidor depois do encerramento não conta como falha recebida pelo player.

**Por que acontece.** [HlsSegmentRepair](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsSegmentRepair.kt) limita as novas consultas dentro da carga. Depois do erro fatal, [PlaybackSourceRenewal](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/PlaybackSourceRenewal.kt) usa o intervalo da sessão, começando em 2, 5 e 15 segundos. A primeira nova preparação ao vivo pode usar `seekToDefaultPosition()`. As seguintes podem recriar o player. O número de GETs em todas as preparações pode ultrapassar o limite da carga original. [LiveWindowPlaybackRecovery](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/LiveWindowPlaybackRecovery.kt) trata outros erros, como perda da janela e playlist travada. Um erro 2004 de segmento por si só não aciona esse mecanismo rápido.

Na lista renovada, o ponto natural ficava sete blocos depois do primeiro. Se o primeiro clipe era 35, o destino era 35 + 7 × 5 = 70. Quando passou a 40, o destino mudou para 75. O primeiro ponto novo pulou o conteúdo do segmento 70, os quadros 5.040 a 5.399. O servidor simulado não entregou esse segmento em nenhum pedido. O player não tinha como exibir esses 360 quadros a partir da resposta 404. [Cargas](C27/dados/segmentos.csv) e [sequência das reaberturas](C27/dados/reaberturas.csv).

### Prazo de repetição que desaparece no leitor

Existe outra condição reproduzível, independente do caso acima. [HlsRepairDataSource](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsRepairDataSource.kt) preserva o erro inicial para evitar que uma falha da recuperação inicie uma sequência extra de cargas. Um segundo ou terceiro 404 com `Retry-After` pode, assim, chegar ao restante do player como o 404 original, sem a indicação nova. [PlaybackOriginCooldowns](../../../app/src/main/java/com/nuvio/tv/core/network/PlaybackRetryAfter.kt) trata explicitamente 429 e 503. Não guarda esse 404. A prova usou o leitor do projeto, servidor HTTP local e reserva controlada.

| Resposta que trouxe a indicação | C26 | Cópia de laboratório |
|---|---|---|
| Primeiro 404, 30 s | Preservou | Preservou |
| Segundo 404, 30 s, ao vivo e VOD | Omitiu nos dois | Preservou nos dois |
| Segundo 404, 8 s com apenas 6 s de reserva | Omitiu | Preservou |
| Terceiro 404, 30 s, ao vivo e VOD | Omitiu nos dois | Preservou nos dois |
| Terceiro 429 ou 503 com 30 s | Preservou nos dois | Preservou nos dois |
| Instrução anterior já cumprida e último 404 sem prazo | Não reaplicou | Não reaplicou |
| Terceira resposta 200 após espera curta | Leu o corpo | Leu o corpo |

Foram 10 pares em duas rodadas, com a mesma quantidade de pedidos e o mesmo código final em cada par. Nos cinco casos de omissão, a [contraprova](C27/lab/contraprova.diff) devolveu a resposta mais recente com a instrução. Isso verifica a fronteira de saída do leitor. Não prova que a mudança impediria reinícios em produção. As falhas persistentes da gravação original não continham esse cabeçalho.

**Risco do repasse direto.** [PlaybackRecoveryIncident](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/PlaybackSourceRenewal.kt) pode iniciar o prazo ao tratar o erro fatal. Se a duração relativa só chegar nesse momento, o tempo já decorrido na reprodução seria contado duas vezes. O teste JVM chamou o código de cálculo da sessão em 18 combinações, sem emitir novos pedidos. Com intervalo medido de 7,877 s até o erro e um prazo hipotético de 30 s, os instantes projetados após o 404 são 9,877 s se o cabeçalho sumir, 37,877 s se começar novamente no erro e 30 s se preservar o vencimento. Com prazo de 8 s e o mesmo intervalo, a cadência de 2 s já leva o retorno a 9,877 s. Reaplicar os 8 s atrasaria o pedido por mais 6 s. Os resultados são projeções do relógio de recuperação.

A opção a desenvolver é registrar o instante monotônico de recebimento e o vencimento válido, reavaliando o prazo restante só para o mesmo objeto, geração e autorização. Não bloquear outro segmento, uma fonte escolhida pelo usuário ou toda a origem por causa de um 404. Preservar datas HTTP, rejeitar instruções conflitantes, descartar estado antigo em troca, saída e cancelamento. Respeitar os limites já existentes para 429 e 503. O repasse direto da contraprova não foi ativado.

[Leitor C26](C27/dados/orig.csv) · [variante local](C27/dados/exp.csv) · [relógios](C27/dados/prazos.csv) · [segunda rodada](C27/dados/repeticao)

### Um único segmento indisponível durante 87 s de observação

O novo grupo G isolou o segmento 75, com quadros 5.400 a 5.759. O servidor contou os pedidos do mesmo segmento inclusive após preparar o player de novo. A regra de retorno foi imposta pelo número do pedido, sem simular um prazo real de CDN. A reserva e as durações de resposta variaram. Houve uma execução por condição. Cada linha é um caso observado, não uma taxa de sucesso.

| Comportamento programado | Pedidos ao bloco | Erros 2004 | Do primeiro erro até novo avanço de áudio e vídeo | Leituras dentro do trecho |
|---|---:|---:|---:|---:|
| Sempre ausente | 6 | 3 | 24,792 s | 0 |
| Volta no terceiro pedido | 3 | 0 | Sem erro fatal | 85 |
| Volta no quarto pedido | 4 | 1 | 2,820 s | 86 |
| Sempre ausente e sinalizado com `EXT-X-GAP` | 3 | 1 | 2,802 s | 0 |
| Voltaria no quarto, mas foi sinalizado com `EXT-X-GAP` | 3 | 1 | 2,888 s | 0 |

- **Sempre ausente.** A primeira carga terminou com 13,875 s de reserva. O erro fatal veio 14,544 s depois. A diferença entre reserva instantânea e relógio inclui amostragem e progresso do player. Os GETs seguintes ao primeiro e ao segundo erro voltaram ao 75. Ao preparar a segunda reabertura, o servidor recebeu dois pedidos do 75 separados por 24 ms. Só há um erro fatal correspondente. Os registros não permitem identificar o autor ou o cancelamento individual dos dois pedidos. O reparo interno de 750 ms não explica diretamente um intervalo de 24 ms. A sondagem de parâmetros de vídeo exige `EXT-X-ENDLIST`, ausente nessa lista ao vivo. O retorno pelo 80 aconteceu quando a janela avançou.
- **Retorno no terceiro.** O leitor sinalizou mídia recebida sem reabrir o player. As imagens amostradas incluíram o quadro 5.402. O maior intervalo registrado entre avanços conjuntos foi 0,661 s. Não há contagem de cada quadro exibido.
- **Retorno no quarto.** A carga terminou com 14,052 s de reserva e, ainda assim, a próxima oportunidade de leitura só ocorreu após o erro 2004. O quarto pedido recebeu o trecho. A primeira leitura dentro dele foi 5.404. Essa observação identifica uma oportunidade de recuperação antecipada se houver informação nova. Não demonstra que um quarto pedido imediato funcionaria em uma CDN real.
- **Lacunas.** A partir do terceiro pedido, a lista seguinte sinalizou o trecho como ausente. Nos dois casos, o primeiro fatal permaneceu e a reabertura foi direto ao 80. No caso permanente sinalizado, o servidor registrou o último 404 aos 49,938 s, depois do encerramento da carga aos 49,131 s. Por isso, a contagem de 404 no servidor não é uma contagem de erros recebidos pelo leitor. No caso de declaração incorreta, o servidor teria entregue o conteúdo ao quarto pedido, como no controle. O quarto pedido nunca ocorreu. O aviso de lacuna não pode ser fabricado pelo app para reduzir o número de erros.

**Critério proposto para a C27.** Manter uma única recuperação por incidente. Preservar o que já está pronto para tocar e só antecipar uma nova oportunidade do mesmo trecho com um sinal novo e verificável, prazo suficiente para transferência e permissão ainda válida. Distinguir republicação da lista de disponibilidade do objeto. Antes de reabrir no ponto padrão, verificar se ele aponta ao mesmo objeto bloqueado. O quarto pedido bem-sucedido refuta bloquear esse objeto indefinidamente. A falta de mídia refuta tentar sem limite. Preservar a intenção de pausa, troca ou saída e invalidar respostas de tentativas antigas. Em VOD, manter a posição do episódio e exigir o mesmo trecho quando a fonte voltar.

Uma próxima instrumentação deve correlacionar, sem guardar URLs ou credenciais, a geração, o identificador da carga, a faixa de bytes pedida, o início e o cancelamento de cada pedido. Isso separaria substituição de carga de duas leituras concorrentes. Não há base para remover um dos pedidos de 24 ms apenas pela proximidade temporal.

[Comparativo dos segmentos](C27/dados/segmentos.csv) · [Reaberturas](C27/dados/reaberturas.csv) · [Condições do leitor](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsRepairDataSource.kt) · [Verificação de lista terminada](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsParameterSetInit.kt)

## 2. Como surgem os 42 segundos

Na C26, [HlsSourceHandoff](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsSourceHandoff.kt) procura identidade de segmento e contexto. [HlsLiveOverlap](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsLiveOverlap.kt) também pode comprovar o reagrupamento de blocos TS após deslocamento deliberado. Sem essa prova e com o usuário acompanhando a transmissão ao vivo em janelas diferentes, a política permite o ponto natural da fonte de destino.

No controle `joint-healthy` da C26 publicada, a cena equivalia a 207,192 s no programa. A janela B começava em 60,060 s e durava 150,150 s. O alvo dentro dela era 147,132 s. O Media3 calculou o ponto padrão de 105,105 s a partir da janela de B. A diferença é **42,027 s**, exatamente a diferença da primeira imagem. Com o player ativo, a amostra estava 41,610 s atrás. Havia apenas 3,018 s publicados após o alvo, contra 45,045 s após o ponto natural. A reserva mínima da captura ativa ocorreu após o recuo e não estava disponível no ponto desejado.

A repetição é consequência da combinação das janelas e da regra de entrada. Não há evidência de uma busca explícita de 42 segundos nem de um defeito do decodificador nesse caso. No teste longo, forçar o alvo conhecido pelo gerador melhorou a posição ativa, mas a reserva desceu para 340 ms e houve novo buffering. O ensaio também incluiu falhas de mídia. O erro fatal posterior não pode ser atribuído somente à escolha do instante.

### Sete trocas com a C26, sem 404 injetado

O grupo P separou a distância até o fim do que B havia publicado da capacidade de identificar a cena. O gerador sabia o instante correto em ambas as fontes. Nos testes com indicação, usou essa informação para incluir `EXT-X-START` com `PRECISE=YES`. O app não recebe esse conhecimento ao abrir fontes arbitrárias. Quando o alvo estava além da janela, o gerador registrou a proposta e não enviou uma instrução inválida. A variante com mais mídia adiantou a janela inteira em 30,030 s e manteve sua duração.

| Condição em B | Mídia após o alvo | Padrão menos alvo | Erro da imagem ativa | Menor reserva ativa | Amostras em buffering após ativar |
|---|---:|---:|---:|---:|---:|
| Sem indicação | 2,360 s | −42,685 s | −41,809 s | 29,177 s | 0 |
| Início indicado perto da borda | 3,426 s | 0 | +0,673 s | 0,206 s | 2 |
| Janela adiantada sem indicação | 33,499 s | −11,546 s | −10,003 s | 38,035 s | 0 |
| Janela adiantada e indicação correta | 32,565 s | 0 | +0,616 s | 28,976 s | 0 |
| Mesma condição com indicação 15,015 s cedo | 32,564 s | −15,015 s | −14,316 s | 43,783 s | 0 |
| Alvo ainda não publicado | Faltavam 26,881 s | −71,926 s | −71,634 s | 38,932 s | 0 |
| Mesmo segmento em duas janelas | 17,311 s | +8,302 s | +0,544 s | 15,385 s | 0 |

A imagem ativa é a primeira leitura válida da superfície a partir da primeira observação de reprodução ativa em B. O erro é relativo à cena em A no instante do comando. Inclui o avanço do vídeo antes da leitura. Não demonstra por si só perda de quadros. A reserva mínima considera leituras ativas até 15 s depois da troca. Duas amostras em buffering podem corresponder a uma única interrupção. [Medições por troca](C27/dados/trocas.csv).

**Resultados que mudam a decisão.** A repetição de cerca de 42 s reapareceu sem erro HTTP. Apontar a cena correta perto da borda trouxe a reserva a 206 ms e houve nova espera mesmo sem falha injetada. Mais conteúdo publicado, por si só, deixou cerca de dez segundos de repetição. Uma indicação errada levou à cena errada mesmo com ampla reserva. O controle com segmento compartilhado se aproximou do alvo apesar do ponto padrão 8,302 s à frente. Nenhuma dessas sete trocas registrou erro fatal.

**O que preservar.** Manter o mapeamento comprovado e exigir margem para o próximo carregamento. Não transferir milissegundos crus entre janelas, aplicar uma compensação fixa, igualar números de sequência de provedores distintos ou confiar apenas no horário de parede. Se B ainda não contém o trecho, a única forma de mantê-lo sem inventar mídia exige que A ainda esteja disponível ou que exista uma cópia autorizada equivalente. Uma eventual espera pela publicação em B teria de ser limitada, cancelável e compatível com o comando de troca. O ponto indicado pelo gerador é um controle de laboratório.

## 3. Um quadro de preparação e uma cena repetida exigem diagnósticos diferentes

O grupo V instrumentou a C26 sem mudar as decisões do player. O usuário simulado voltou manualmente no programa antes da troca. A fonte A entrega blocos de 3,003 s. A fonte B reúne cinco deles em um único objeto TS de 15,015 s. Na transferência lenta, o servidor liberou 510.000 bytes por vez, com intervalos de 700 ms. O bloco 55 tinha 1.257.908 bytes. Havia cerca de 38 s publicados depois da cena. Nenhum 404 foi programado nesse grupo.

**Quadro provisório.** Na segunda troca normal de `c27cover-V`, a tela composta exibiu o quadro 3.960. A superfície o registrou 6,949 s atrás do alvo. O player buscou a posição 112,065 s. A primeira leitura ativa foi o quadro 4.127, a +16 ms da referência. Esse caso confirma que pelo menos uma imagem anterior pode ficar visível no emulador mesmo quando a reprodução ativa se alinha.

**Repetição em movimento.** Nas quatro trocas lentas sem indicação de início dos dois grupos V, a primeira imagem ativa ficou entre 5,339 s e 5,968 s atrás do comando. Na primeira, a tela passou pelos quadros 3.960, 3.990, 4.007, 4.021, 4.030, 4.042, 4.048, 4.056 e 4.067. O alvo estava perto do quadro 4.129. Mesmo na primeira amostra a partir do quinto segundo da troca, as quatro superfícies ainda estavam entre 2,541 s e 3,755 s atrás. Não era apenas um quadro residual. Nas duas trocas lentas com o início informado pelo gerador, a imagem ativa ficou a +0,268 s e +1,034 s. Em uma delas nenhuma leitura da tela composta foi legível após o novo player. Essa amostra serve para a superfície, não para demonstrar visibilidade.

### O que o código permite

Em [PlayerRuntimeControllerInitialization](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerRuntimeControllerInitialization.kt), `alignBeforeReady` só aceita uma confirmação válida enquanto o player está em `STATE_BUFFERING`, com o comando pendente e o mesmo contexto. Ao entrar em `STATE_READY`, ele consome a transferência e ainda pode usar prova já disponível em `destination`. O marcador `verified` registra o caminho antecipado. Sua ausência isolada não significa que faltou prova no segundo caminho. Se o conteúdo ainda não pôde ser comparado, o caminho de atraso manual pode preservar a distância ao fim em vez da cena. Uma confirmação posterior não autoriza uma segunda busca.

Em `c27study-V`, primeira transferência lenta, o servidor iniciou o envio do bloco 55 aos 8,100 s. A busca ocorreu aos 8,800 s, em 106,145 s da janela B. O alvo era 112,151 s. O envio completo precisaria de pelo menos 1,400 s nas condições impostas. O novo ponto ficou 6,006 s antes do desejado. Essa sequência é compatível com uma decisão anterior à chegada dos bytes necessários. Nas quatro transferências lentas de V e nas duas de W sem indicação do servidor, o destino de busca coincidiu exatamente com o que preserva a distância ao fim da janela. O teste de início abaixo separa a hipótese do efeito visual.

### Manter a tela de carregamento por mais tempo

No grupo W, o teste adiou a remoção pelo evento de primeiro quadro até o sinal de reprodução quando havia uma transferência pendente elegível. A instrumentação registrou a retenção e a liberação nos seis casos. Nas duas transferências lentas sem indicação, ainda houve seis e cinco leituras antigas na tela já com a reprodução ativa. A superfície ativa ficou 5,000 s e 5,562 s atrás. A cobertura isolada não resolveu o recuo.

Também houve um caso normal com a imagem 3.960 repetida em sete capturas, seguida de leitura ativa 8,146 s atrás do comando. A tela de carregamento já estava desativada em amostras com o player novamente em preparação. Houve um erro de carga HTTP sem código de resposta e sem erro fatal em W com início sugerido e outro em V em uma troca normal. O tempo de execução e os descartes variaram entre os emuladores. Esses resultados impedem aprovar a mudança isolada e não permitem atribuir todas as diferenças à cobertura.

### Contraprova com o leitor da C26

Recriei a primeira transferência lenta de V na JVM. Usei os mesmos arquivos do emulador, o parser do Media3 e as implementações de `HlsLiveOverlap` e `HlsSourceHandoff` da C26. A começou no clipe 52 e a posição foi 16,055 s. B começou no 20. As partes já conhecidas iam de 56 a 59. A preservação da distância até o fim produziu 150,150 − 60,060 + 16,055 = **106,145 s**, exatamente o destino registrado no emulador. Com as partes comprovadas, o destino foi **112,151 s**.

| Entrada na comparação | Posição comprovada | Notificações |
|---|---:|---:|
| 510.000 bytes, 1.020.000 ou 1.257.907 bytes | Nenhuma nos três | 0 |
| 1.257.908 bytes originais | 112,151 s | 1 |
| Alteração de um byte na parte atual ou na última parte conhecida | Nenhuma nos dois | 0 |
| Um byte alterado no prefixo desconhecido | 112,151 s | 1 |
| Bloco correto terminado após desligar o observador | 112,151 s | 0 |

A última diferença rejeitada importa. Confirmar cedo demais aceitaria conteúdo que pode divergir na continuação. O prefixo anterior ao material conhecido não participa da prova. Ela não certifica o objeto inteiro nem autoriza escolher uma cena dentro do prefixo. O leitor também recusou transferir o atraso em janelas com lacuna ou descontinuidade. Desligar o observador demonstrou que a comparação pode terminar sem notificar o controlador. Esse teste não reproduz o agendamento das threads da TV. [Código](C27/lab/Trecho.kt) e [oito resultados](C27/dados/trecho.csv).

### Espera limitada ao trecho que já está em comparação

U preservou a C26. R só adiou a autorização de início se o controlador original já permitia tocar, o leitor já tinha identificado uma possível divisão do bloco e o observador ainda estava conectado. A leitura seguiu normalmente. T combinou R e a cobertura de W. O experimento não solicitou uma busca posterior ao início e não criou uma segunda rotina de rede.

O teste usou um limite nominal de 1,2 s, reavaliado pelo Media3 ao consultar a condição de início. O intervalo observado pode ultrapassar esse valor entre consultas ou até a nova posição ficar pronta. O número serviu para provocar uma fronteira mensurável entre transferências com pausas de 700 ms e 1.750 ms. É uma espera de preparação, sem avanço ou retrocesso fixo da posição. Não é um parâmetro recomendado para distribuição.

| Grupo | Transferência | Confirmação antecipada | Intervalo até liberar¹ | Vídeo ativo após | Erro ativo | Tela antiga antes / durante | Leituras válidas |
|---|---|---|---:|---:|---:|---:|---:|
| U | Normal 1 | Não | — | 3,307 s | +0,810 s | 0 / 0 | 5 de 7 |
| U | Lenta 1 | Não | — | 3,298 s | −5,172 s | 1 / 5 | 6 de 7 |
| U | Muito lenta | Não | — | 3,226 s | −5,502 s | 1 / 5 | 6 de 6 |
| U | Lenta com indicação | Sim | — | 3,823 s | +0,620 s | 0 / 0 | 3 de 10 |
| U | Lenta 2 | Não | — | 3,227 s | −5,452 s | 1 / 4 | 5 de 6 |
| U | Normal 2 | Não | — | 2,514 s | −5,996 s | 1 / 6 | 7 de 8 |
| R | Normal 1 | Sim | 0,000 s | 2,750 s | +0,738 s | 0 / 0 | 6 de 9 |
| R | Lenta 1 | Sim | 1,690 s | 2,986 s | +0,167 s | 7 / 0 | 14 de 17 |
| R | Muito lenta | Não | 1,204 s | 2,912 s | −5,747 s | 7 / 7 | 14 de 16 |
| R | Lenta com indicação | Sim | 0,000 s | 3,225 s | +0,329 s | 0 / 0 | 6 de 17 |
| R | Lenta 2 | Sim | 1,592 s | 2,949 s | +0,274 s | 5 / 0 | 12 de 15 |
| R | Normal 2 | Sim | 0,000 s | 1,821 s | +0,626 s | 0 / 0 | 8 de 11 |
| T | Normal 1 | Sim | 0,000 s | 2,302 s | +0,224 s | 0 / 0 | 5 de 10 |
| T | Lenta 1 | Não | 1,203 s | 2,940 s | −5,649 s | 0 / 7 | 7 de 13 |
| T | Muito lenta | Não | 1,206 s | 3,216 s | −5,698 s | 1 / 5 | 6 de 12 |
| T | Lenta com indicação | Sim | 0,000 s | 3,564 s | +0,544 s | 0 / 0 | 5 de 14 |
| T | Lenta 2 | Sim | 1,121 s | 3,062 s | +0,398 s | 0 / 0 | 4 de 12 |
| T | Normal 2 | Não | 0,000 s | 2,374 s | −5,658 s | 0 / 8 | 8 de 10 |

¹ O intervalo começa na primeira consulta em que o controlador original poderia iniciar e termina na primeira liberação efetiva do experimento. Inclui eventual busca para a cena verificada e uma nova preparação. Não corresponde diretamente ao tempo extra para o usuário. O início ativo é medido desde o comando. As amostras de tela antiga são classificadas pelo início da captura em relação à primeira leitura ativa. Um zero não garante ausência entre amostras.

**Controle repetido.** U completou as seis trocas. As duas lentas sem indicação de início repetiram mais de cinco segundos. Somadas às quatro de V, foram seis buscas em que o ponto escolhido coincidiu com a preservação do atraso, com recuos ativos de 5,172 s a 5,968 s. U também recuou 5,996 s em uma troca normal. Nas seis transferências lentas, os destinos estão registrados, mas nem todos os casos com imagem correta registraram uma busca. Um evento de troca sem o marcador antecipado também pode terminar na cena correta.

**Espera isolada.** Nas duas trocas lentas de R, a confirmação chegou 1,172 s e 1,182 s após o primeiro momento em que o controlador original permitiria iniciar. As duas ficaram a menos de 30 ms do limite do ensaio. O destino coincidiu com a cena nos dois casos. O registro de liberação veio respectivamente 518 ms e 410 ms depois da confirmação, já com a busca realizada. Por isso, ler 1,690 s e 1,592 s como espera deliberada para completar o bloco superestimaria o intervalo. O quadro 3.960 ainda apareceu na tela antes da reprodução ativa.

**Prova tardia.** Na interrupção mais longa entre remessas de R, o controlador liberou o início após 1,204 s. O leitor terminou a comparação 2,422 s depois da liberação, com o observador já desconectado. A busca foi para 106,431 s, em vez dos 112,437 s equivalentes. A primeira leitura ativa ficou 5,747 s atrás. A confirmação tardia não gerou uma segunda busca. Esse resultado confirma que a ordem dos eventos pode produzir repetição de cena quando a transferência é lenta.

**Espera e cobertura juntas.** Em T, uma das duas trocas lentas retomou a reprodução a +0,398 s do alvo. Nenhuma imagem antiga foi detectada entre as quatro leituras legíveis da tela nessa troca. Na outra, a comparação terminou 101 ms depois da liberação e o recuo ativo foi de 5,649 s. No caso muito lento, a comparação terminou 2,761 s depois da liberação e o recuo foi de 5,698 s. A segunda troca normal também recuou 5,658 s. Nela, o servidor registrou pedidos das partes 56 a 59 em A e do bloco 55 em B, mas não houve registro de uma divisão candidata no leitor. Pedidos não comprovam leituras completas nem uma divisão válida. Não é possível isolar por esses eventos se faltou material anterior, a lista chegou tarde ou outra condição de elegibilidade impediu a comparação.

**Decisão.** O teste confirmou a disputa entre os tempos de leitura e de início. Nenhuma das soluções avaliadas merece ativação geral. A espera limitada ajudou em condições específicas, preservou o problema visual em R e falhou quando o trecho chegou tarde. A combinação em T também falhou em uma troca normal. O volume de amostras e as diferenças entre executores não permitem atribuir causalmente essa última falha à cobertura. Aumentar um prazo para capturar mais casos agravaria o risco de uma troca demorada.

### Proposta técnica para a próxima etapa

1. **Antes de uma troca**, distinguir a entrada ao vivo do atraso manual. Registrar o motivo de elegibilidade ou rejeição, incluindo publicação disponível, presença de material anterior completo e margem de mídia. Usar somente identificadores locais de sessão.
2. **Enquanto o mesmo comando estiver ativo**, separar uma posição provisória de uma posição final. Avaliar o tempo restante com base no progresso da leitura já em andamento e em um orçamento único. Recusar confirmação ambígua, incompleta ou sem margem. Cancelar em pausa, retorno, nova troca, mudança de faixa, saída ou perda de autorização. Não iniciar uma segunda leitura especulativa.
3. **Na transição visível**, medir o quadro anterior, o destino do comando e a primeira imagem efetivamente legível após a posição final. Liberar áudio e vídeo de forma coordenada, preservando a lógica de reprodução em túnel e a preferência de exibir o carregamento. Evitar nova busca que corrija o passado depois de exibir a cena.
4. **Para aprovação**, repetir os controles normais, lentos, muito lentos e sem coincidência. Incluir 404 durante a troca, cancelamento, pausa, tela de carregamento desativada, áudio alternativo, legendas, reprodução em túnel, VOD e sessões longas. Comparar individualmente tempo de retomada, imagens efetivamente exibidas, progresso de áudio, sincronismo e descartes. Não aprovar uma melhora média que esconda regressão reproduzível.

## 4. Qualidade audiovisual e alcance da evidência

As 48 execuções novas incluídas nas comparações registraram vídeo ativo em 1920×1080 e velocidade 1,0 nesta mídia sintética. Em todas houve progresso dos contadores de saída de áudio e vídeo. As 36 trocas com captura de tela terminaram sem erro fatal, inclusive aquelas que repetiram cenas. Houve seis erros 2004 nos cinco testes de segmento, distribuídos por quatro condições. Um indicador de sucesso baseado apenas em ausência de erro fatal seria insuficiente.

- Em U, o teste registrou cinco notificações de erro de carga sem código HTTP, relativas a três identificadores. Duas notificações de um mesmo identificador não provam dois pedidos independentes. Uma troca lenta e a segunda troca normal repetiram conteúdo mesmo sem esses erros. R e T não registraram erros de carga. A diferença de tempo de execução entre as máquinas impede concluir que a espera reduziria erros de rede.
- Os incrementos dos contadores de descarte nas amostras ativas variaram de 2 a 127 por cenário, com durações diferentes. Nas seis trocas de U, o intervalo foi de 17 a 39. Em R foi de 2 a 6 e em T, de 4 a 14. As capturas adicionam trabalho e têm cadência variável. Não há base para extrapolar uma melhora de CPU ou fluidez na TCL P755.
- O teste independente confirmou os 4.320 quadros numerados e 60 tons AAC do material de referência. A análise de saída do emulador lê identificadores de imagem e contadores dos decodificadores. Não capturou o áudio reproduzido pela TV. Uma tela antiga em movimento não comprova que o áudio repetiu junto.
- A lógica normal, a assinatura, a identidade de pacote, os dados e os ajustes audiovisuais da C26 foram preservados. Não houve instalação física nem teste de atualização nesta investigação.

As [tabelas de execução](C27/dados/execucoes.csv), [tela](C27/dados/tela.csv) e [posição](C27/dados/trocas.csv) foram reconstruídas dos eventos. A base reúne 11 execuções históricas e 48 novas válidas. O grupo preliminar excluído está listado separadamente.

## Como reproduzir e interpretar os registros

O código do player usado como controle é o da [C26 distribuída](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/afc8795d194c8cdeaa3dc31ee0284237a2ab85f2). Foram acrescentados testes em `app/src/androidTest` e instruções de execução em execuções isoladas para TV. Os nomes `C26-96` e `C26-179` identificam a origem das medições anteriores, não a duração de cada cenário individual. Os testes novos têm mídia sintética, perfil de teste e servidor HTTP do emulador. Os instantes são expressos em milissegundos, exceto onde indicado.

- [Cenários da origem e da tela](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50722128809) na revisão `785a20505`. G controla disponibilidade e declarações de lacuna. P varia a janela e as instruções de início. V compara a superfície do player com a tela composta.
- [Contraprova de exibição](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50722366202) na revisão `467b8722a`. V é o controle. W usa uma alteração limitada a uma cópia de FullDebug no executor. O [script experimental](../../../scripts/c17/c27-overlay-study.py) exige o modo específico do teste. Ele não é aplicado ao aplicativo de distribuição.
- [Experimento preliminar descartado](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50724002672) na revisão `2679b00fe`. A execução passou na verificação inicial, que exigia apenas a tentativa de troca. As 12 trocas experimentais de R e T terminaram antes de reproduzir B. Descartei essa série inteira, incluindo as seis trocas de controle U, das comparações de eficácia. [Registros preliminares](C27/dados/preliminar.csv).
- [Repetição do teste de início](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50725562432) na revisão `3ab9ca9c5`. U é o controle. R usa um [experimento de espera limitada](../../../scripts/c17/c27-start-study.py). T usa também o experimento da tela. R e T geram uma diferença local no executor de testes. A compilação da distribuição não a recebe. A [primeira execução do controle U](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50725562432/job/156528033391) perdeu a conexão com o emulador durante a preparação, antes do teste. O artefato 17406870789 não possui observações e foi excluído. A repetição de U concluiu as seis trocas e gerou o artefato 17407173830. R e T pertencem à primeira execução.
- [Testes sintéticos](../../../app/src/androidTest/java/com/nuvio/tv/ui/screens/player/C27Study.kt), [servidor e amostragem](../../../app/src/androidTest/java/com/nuvio/tv/ui/screens/player/C24SportTest.kt), [identificadores e hashes dos artefatos](C27/dados/android.csv). Os arquivos de mídia têm o mesmo manifesto de resumos nas quatro execuções. No laboratório, a decodificação independente de 12 blocos agrupados confirmou os 4.320 quadros numerados e os 60 tons AAC na referência. Isso não significa que todos chegaram ao player no teste de falha.
- O vídeo é 1920×1080, a 24.000/1.001 quadros por segundo. Cada grupo contém cinco partes de 72 quadros. Os dados das tabelas de posição usam a referência do comando do gerador, não a do primeiro evento recebido pelo player. As imagens são amostras, não uma contagem integral do que foi exibido.
- A medição da tela ocorre com captura temporária no emulador. O teste lê o marcador numérico e descarta a imagem. O teste solicita capturas até 5,5 s após a troca. O resumo só usa capturas que começaram a partir da primeira observação do novo player. O relógio da captura registra início e conclusão. A leitura da superfície é assíncrona. O relógio de cada uma não é sincronizado quadro a quadro. `tela_antiga` e `superficie_antiga` contam amostras mais de 1 s atrás do comando. O limite distingue o desvio de vários segundos de pequenas diferenças de amostragem. Não é um valor de correção do player. Imagem não legível pode significar cobertura, animação ou falha de leitura.
- Em [tela.csv](C27/dados/tela.csv), o alvo equivalente ajusta a diferença entre o instante da amostra e a posição efetivamente passada ao comando. O erro da imagem continua relativo à amostra do comando. A comparação com uma preservação do atraso vale para as janelas contínuas de 60,060 e 150,150 s do teste. Uma busca só é classificada quando foi registrado o evento de descontinuidade de posição por busca. Sem o evento, não se infere o destino. `verificado` indica o evento de confirmação antecipada. O relógio monotônico do experimento mede diferenças internas e não é somado ao relógio do servidor.
- `bothMs` soma intervalos entre avanços conjuntos dos contadores de saída com limite de 250 ms por leitura. `worstGap` registra o maior intervalo observado entre avanços conjuntos. `sportBoth` marca a primeira constatação desse avanço em uma tentativa. Esses registros não medem sincronismo labial. Taxa de quadros descartados e tempo de CPU dependem do executor. Não se comparam diretamente com o processador ARM da TV.

**Falha na instrumentação.** A primeira versão da cópia de teste usou delegação automática do Kotlin sobre a interface Java `LoadControl`. Métodos com implementação padrão não foram encaminhados ao controlador real. Extraí e compilei as duas versões da função experimental. Com um controlador de referência, cinco chamadas independentes terminaram com `not implemented` na antiga e as cinco foram repassadas na corrigida. A verificação do Android passou a exigir nova tentativa, progresso conjunto em B após o comando e ausência de término por erro. O problema foi introduzido no experimento, sem alterar a C26. [Resultados](C27/dados/delegacao.csv) e [contraprova](C27/lab/delegacao.sh).

A partir da raiz do repositório, com Python 3.11+, os comandos abaixo recalculam os CSVs a partir dos eventos preservados. O segundo grupo também baixa os artefatos de teste enquanto estiverem disponíveis, com GitHub CLI, FFmpeg e NumPy. O último grupo executa a bancada HTTP e a contraprova de leitura dos blocos TS com JDK 17, SDK Android e `patch`. Use diretórios de saída novos.

```sh
d=docs/optimization/tcl-p755
lab="$d/C27/lab"
mkdir -p /tmp/c27-leitura
cp "$d/C27/dados/eventos.csv" /tmp/c27-leitura/
python3 "$lab/medir.py" /tmp/c27-leitura
python3 "$lab/validar.py" "$d/C27/dados"
python3 "$lab/conferir.py" "$d/C27/dados"

python3 "$lab/baixar.py" /tmp/c27-android
python3 "$lab/reunir.py" "$d/C26/validacao/data" /tmp/c27-android
python3 "$lab/medir.py" /tmp/c27-android/dados
python3 "$lab/midia.py" /tmp/c27-android

bash "$lab/reproduzir.sh" /tmp/c27-http -Pdebuggable=true
bash "$lab/trecho.sh" /tmp/c27-http /tmp/c27-android/c27study-timeline
bash "$lab/delegacao.sh" /tmp/c27-http
```

[Eventos ordenados por ensaio](C27/dados/eventos.csv) · [execuções](C27/dados/execucoes.csv) · [mídia](C27/dados/midia.csv) · [108 testes locais](C27/dados/regressao.csv)

## Validação física em andamento

Nenhum dos achados novos constitui teste físico da C27 ou confirmação sobre o BestCine. Para relacionar uma ocorrência física ao caso correto, os dados mais úteis são o horário, canal ou programa, fonte de origem e destino, posição ao vivo ou atraso manual, se o som repetiu, e os eventos de erro, reserva, troca e reabertura. Uma gravação que pegue o instante anterior ao comando e os dez segundos seguintes ajuda a distinguir um quadro parado de uma cena efetivamente repetida. Remova URLs assinadas e dados pessoais.

Nenhuma mudança permanente foi feita em áudio, imagem, resolução, faixas, seleção de variante, velocidade ou buffer. As medições não comprovam desempenho físico, HDR, Dolby, passthrough, sincronismo labial ou consumo de CPU na TCL P755. Nenhum APK da C27 foi assinado ou publicado durante esta investigação.
