# NuvioTV Plus para TCL P755 • investigação para a C28

**A C27 permanece como versão de referência.** Investiguei dois sintomas que podem aparecer na mesma transmissão e têm causas distintas no laboratório. O 404 persistente leva a novas preparações enquanto o destino natural ainda aponta para o conteúdo recusado. A repetição de aproximadamente 42 s ocorreu na troca para uma janela diferente, sem precisar de uma falha de segmento.

| Questão | Evidência mais útil | Decisão para a C28 |
|---|---|---|
| O arquivo voltou depois do terceiro 404 | O leitor restrito recuperou os dois blocos sem reabertura. A C27 reabriu nas duas rodadas | Prosseguir em protótipo, validar a saída audiovisual |
| O arquivo continuou ausente | Os três leitores terminaram com três erros fatais cada no ensaio de ausência do grupo Q/S/Y | Coordenar as tentativas por incidente e não prometer recuperar mídia ausente |
| Existe outra variante | Em duas execuções do mesmo cenário o player buscou o bloco seguinte sem sequer pedir a cópia correta | Conferir a linha do tempo antes de confiar na troca |
| Há 42 s de repetição | Reproduzida em quatro controles sem 404. A indicação exata perto do fim provocou espera em dois de dois casos | Confirmar a identidade da cena e a margem real antes da ativação |

A série completa tem **46 ensaios no Android TV, 28.142 eventos preservados e nove artefatos verificados**. Os testes compararam cópias FullDebug em emuladores x86_64 API 36. Os fluxos ativos amostrados permaneceram em 1920 × 1080 a 1×, com descartes de quadros registrados. Não houve medição física da C28 na P755. Nenhum desses resultados autoriza concluir que a troca é imperceptível ou que a qualidade do dispositivo foi validada.

## 1. O que reiniciou no 404 persistente

Reconstituí os [32.490 eventos de referência](C27/validacao/data/eventos.csv). Os dois ensaios de ausência permanente se referem ao bloco 70. Ele reunia as partes 70 a 74, totalizando 15,015 s e 360 quadros com áudio. A playlist continuou indicando o objeto, mas o servidor se recusou a entregar o conteúdo.

| Medição na C27 | Sem instrução de espera | Com instrução de espera |
|---|---:|---:|
| Pedidos ao bloco durante o ensaio | 5 | 6 |
| Reserva ao terminar a primeira carga com erro | 8,605 s | 10,638 s |
| Do término da carga ao primeiro erro 2004 | 8,531 s | 10,524 s |
| Tentativas novas após o primeiro erro | 3 | 3 |
| Novas instâncias do player | 2 | 2 |
| Do primeiro fatal até voltar o avanço de áudio e vídeo | 24,001 s | 24,270 s |
| Amostras do trecho indisponível | 0 | 0 |

A reprodução consumiu a reserva quase até o fim antes do erro fatal. No caso sem instrução, a aplicação recebeu o 2004 em 46,997 s de ensaio. Os pedidos seguintes vieram em 49,034 s, 54,634 s e 70,194 s. Os dois primeiros pediram o bloco 70 e receberam 404. O terceiro pediu o 75 e obteve dados. Áudio e vídeo voltaram a avançar em 70,998 s. Esse retorno deixou de fora o trecho ausente.

**Por que o mesmo objeto volta a ser solicitado.** O [coordenador de recuperação](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/PlaybackSourceRenewal.kt) começa com esperas de 2, 5 e 15 segundos. No primeiro retorno pode preparar de novo o mesmo ExoPlayer. Nos seguintes pode liberar e recriar o player. Na transmissão ao vivo, o retorno natural de B ficava 105,105 s depois do início da janela, na oitava posição da lista. Quando o primeiro bloco era 35, essa posição apontava ao 70. Quando a janela avançou para 40, apontou ao 75. O destino previsto coincidiu com o pedido seguinte nos sete retornos avaliados, incluindo o controle temporário.

**Contraprova contra o bloqueio de uma URL.** Em `hole-fourth` o mesmo objeto voltou no primeiro pedido após o fatal. A reprodução conjunta retornou em 2,373 s e houve 112 leituras dentro do trecho. Suprimir o pedido por identidade teria suprimido um sucesso. Um 404 isolado não prova que o arquivo foi apagado.

**O que ainda pode ser evitado.** No modelo retrospectivo, verificar a resposta do primeiro pedido de mídia de cada tentativa antes de reconstruir a reprodução retiraria duas preparações sem dados por ocorrência permanente. Mantive pedidos e horários idênticos. O ganho de tempo nesse modelo é zero. Para converter a ideia em código seria necessário transferir a mesma resposta autorizada para a carga do Media3 uma única vez, sem consulta paralela, sem repetir o download e sem aceitar uma resposta após pausa, busca ou troca. O modelo usa os resultados observados e não demonstra que tal transferência funcione no player. A C27 não possui essa barreira.

[Incidentes e instâncias](C28/data/incidentes.csv) · [Cronologia](C28/data/retomadas.csv) · [Projeção com horários mantidos](C28/data/projecao.csv)

## 2. Há oportunidade depois do terceiro 404

O [leitor da C27](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsRepairDataSource.kt) consegue repetir uma leitura antes de entregar amostras ao extrator. Depois do terceiro 404, o [controle de segmento](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsSegmentRepair.kt) aceita uma espera curta explícita ou uma publicação mais nova já observada durante o pedido. Uma publicação que chega um pouco depois pode encontrar a carga encerrada.

Comparei três versões no mesmo servidor HTTP local, usando o leitor de produção, OkHttp, uma janela de reprodução simulada e o mesmo objeto H.264/AAC de 1.253.020 bytes. O servidor deu uma instrução curta no segundo erro e nenhuma no terceiro nos dois casos de retorno tardio. O relógio da bancada desconta o tempo real transcorrido da reserva simulada. Um teste HTTP bem-sucedido não mede a saída dos decodificadores.

- **Controle C27.** A regra distribuída encerrou a carga após o terceiro erro nos dois casos.
- **Espera ampla.** O carregador aguardou uma publicação espontânea por até quatro segundos, limitado pela reserva e pela transferência estimada. O vencimento sozinho não iniciou pedido. A primeira versão recuperou os dois objetos, mas falhou em um teste de persistência. O terceiro pedido já havia consumido uma mudança da lista e a espera seguinte excedeu o limite de quatro segundos do teste. Descartei essa versão.
- **Espera restrita.** Só inicia a nova espera quando o terceiro pedido foi autorizado por uma instrução curta do servidor no segundo 404 e a playlist ainda não tinha avançado. Mantém os caminhos já permitidos na C27. Continua exigindo a mesma linha do tempo e bloqueia resposta vencida, recurso trocado ou reserva insuficiente. Não envia um quinto pedido na carga. A regra adicional só vale para a lista ao vivo.

| Caso local | C27 | Experiência restrita |
|---|---|---|
| Nova publicação programada 250 ms após o início do terceiro GET | Encerrou em 404 | Quarto GET com mídia íntegra |
| Nova publicação após 2.250 ms | Encerrou em 404 | Quarto GET com mídia íntegra |
| Atualização, mas a origem continua recusando | Três pedidos | Quatro pedidos, ainda 404 |
| Nenhuma atualização | Encerrou sem quarto pedido | Sem quarto pedido, espera adicional de cerca de 4 s |
| Cancelamento, nova URL, descontinuidade, mudança de posição temporal ou velocidade | Sem quarto pedido | Sem quarto pedido |
| Conteúdo adulterado em uma resposta 200 | Sem quarto pedido | Corpo recebido, divergência identificada pelo verificador externo |

**Limite relevante.** A publicação é apenas uma oportunidade de leitura. A bancada tinha o SHA-256 correto antes do teste. O aplicativo normalmente não dispõe desse dado. A alteração proposital de um byte chegou ao consumidor no experimento. Isso impede tratar um código 200 como garantia de integridade audiovisual. Nos casos permanentes históricos, a C27 já tinha consumido a atualização para o terceiro pedido ou utilizado o quarto. A regra restrita não teria recuperado esses dois blocos.

### Tentativa de outra variante

A [bancada de rotas](C28/data/rotas.csv) chamou o método real de erro do Media3 com seleção simulada. Quando a faixa alternativa estava disponível, o Media3 solicitou a exclusão da faixa que falhou. A bancada fez a leitura seguinte. Apenas a cópia equivalente devolveu exatamente os bytes originais. Uma segunda rota ausente também falhou. Uma cena diferente, uma alteração só no áudio e um arquivo encurtado em um pacote TS foram recebidos como dados e divergiram da referência. A igualdade de resolução anunciada não certifica o conteúdo.

Não há justificativa para reescrever o endereço, forçar outra qualidade, selecionar uma faixa diferente ou lançar um segundo recuperador em paralelo. A [RFC 8216, seção 6.2.4](https://www.rfc-editor.org/rfc/rfc8216#section-6.2.4) estabelece correspondência de conteúdo, timestamps e descontinuidades entre variantes. A [seção 6.3.4](https://www.rfc-editor.org/rfc/rfc8216#section-6.3.4) recomenda conferir URI e intervalo de bytes ao atualizar a mesma sequência. Uma mudança inesperada pode indicar defeito de publicação.

[Leitor C27](C28/data/http-c27.csv) · [Espera ampla](C28/data/http-espera.csv) · [Espera restrita](C28/data/http-restrita.csv) · [Falha de regressão](C28/data/regressao-ampla.txt) · [Regressão após restringir](C28/data/regressao-restrita.txt)

## 3. De onde vêm os 42 segundos

No controle K da C27, A tinha janela de 60,060 s, com partes de 3,003 s. B tinha janela de 150,150 s, com blocos de 15,015 s. A cena estava em 207,288 s no relógio do gerador. A janela de B começava em 60,060 s. A mesma cena ficava, portanto, em **147,228 s dentro de B**. O ponto padrão calculado pelo Media3 era **105,105 s**. A diferença foi de 42,123 s antes de a imagem avançar. Na primeira amostra em reprodução ativa o desvio foi de −41,914 s. No controle C foi de −42,341 s. Não houve 404 nesses dois ensaios.

O [código de transferência](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsSourceHandoff.kt) só captura a prova por bytes após atraso deliberado. Quando o usuário está acompanhando o ao vivo, as janelas são diferentes e não há correspondência de segmento, ele deixa B usar o início natural. Mesmo forçando o modo deliberado em bancada, o [comparador existente](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsLiveOverlap.kt) não resolveu esse caso. O bloco de B terminava na parte atual, sem a vizinha posterior, e o início do bloco continha duas partes de A ainda desconhecidas.

Há também uma particularidade do gerador. O caso `joint-healthy` contém a sequência de letras `alt` em `healthy`. O teste histórico anunciava duas variantes. A primeira rota efetivamente solicitada foi a 1. O leitor estrito de reparo da C27 aceita apenas uma variante. O caso histórico `ab-explicit` usou a rota 0, sem lista mestre, e recuou 41,937 s antes da ordem manual posterior. Por isso a presença de duas variantes não é condição necessária para reproduzir o sintoma.

### O que os bytes permitem identificar

Implementei uma prova de laboratório para o final de um bloco TS. Ela guarda o tamanho e o resumo das partes de A, compara três partes consecutivas com o fim de cada bloco recebido de B e exige uma posição única incluindo a cena atual. A função que compara os bytes não recebe horário do canal, nome do arquivo, número da sequência ou posição correta do gerador. A identificação foi confrontada com o gerador depois do cálculo.

| Caso histórico | Referência do comando em B | Calculado na reconstrução | Mídia depois da cena |
|---|---:|---:|---:|
| K, duas variantes | 147,261 s | 147,261 s | 2,889 s |
| C, duas variantes | 147,529 s | 147,529 s | 2,621 s |
| K, uma variante, antes da busca manual | 147,180 s | Sem dados suficientes até a ativação | 2,970 s |

Os 33 ms entre 147,228 s e 147,261 s são o avanço entre a leitura do teste e a posição efetivamente passada pelo comando. Os pedidos na reconstrução foram limitados àqueles iniciados até a primeira observação de reprodução ativa em B. O registro de um pedido não comprova o instante de conclusão. No terceiro caso, o pedido do bloco necessário começou 30 ms após a ativação, de modo que nem essa condição otimista bastou.

O leitor experimental Kotlin acertou 12 posições ao variar a janela e o tamanho das remessas. Isso inclui cenários em que todos os bytes necessários foram fornecidos em bancada. A verificação independente rejeitou áudio ou vídeo modificado no trecho comparado, corpo incompleto e correspondência ambígua. Uma mudança anterior às três partes passou sem detecção. A prova só atesta o final comparado e pressupõe tempos confiáveis. Cada rodada percorreu 3.779.364 bytes e processou 2.783.340 bytes em resumos no destino, além do custo em A. Não há medição de CPU na televisão. Portanto, manter a análise sempre ligada em todos os canais não está aprovado.

### Identificar a posição ainda não resolve a reserva

| Publicação de B | Cena equivalente no controle K | Mídia após a cena | Margem usada hoje na C27 |
|---|---:|---:|---|
| Inicial | 147,261 s | 2,889 s | Insuficiente |
| Uma atualização | 132,246 s | 17,904 s | Insuficiente |
| Duas atualizações | 117,231 s | 32,919 s | Suficiente |
| Três atualizações | 102,216 s | 47,934 s | Suficiente |

Para o alvo do teste, a função `safeTail` da C27 exige 31,5 s à frente. A [RFC 8216, seção 6.3.3](https://www.rfc-editor.org/rfc/rfc8216#section-6.3.3) aconselha evitar iniciar em um segmento que comece a menos de três durações-alvo do fim. Para a indicação `EXT-X-START`, a [seção 4.3.5.2](https://www.rfc-editor.org/rfc/rfc8216#section-4.3.5.2) recomenda a mesma distância para o ponto de início. O segmento e o ponto dentro dele têm posições diferentes. Nenhum desses critérios justifica deslocar artificialmente a cena.

A primeira nova carga na janela seguinte apareceu cerca de oito segundos após o comando. Exigir várias atualizações com o usuário parado pode causar uma espera pior que o problema original. Manter A em movimento também faz a cena de referência avançar. Nesse caso é necessário recalcular a posição no instante efetivo de entrega. Transferir a posição congelada repetiria o tempo transcorrido. O estudo não recomenda saltar 42 s, impor uma velocidade diferente ou realizar uma busca corretiva depois de começar a exibir B.

[Reconstrução](C28/data/identidade.csv) · [Leitura incremental](C28/data/borda.csv) · [Controles negativos](C28/data/contraprovas.csv) · [Quadros e tons](C28/data/decodificacao.csv)

## 4. Contraprovas no Android TV

O [servidor da bancada](../../../app/src/androidTest/java/com/nuvio/tv/ui/screens/player/C24SportTest.kt) publica uma transmissão HLS numerada em tempo real dentro do emulador. O [roteiro C28](../../../app/src/androidTest/java/com/nuvio/tv/ui/screens/player/C28Study.kt) modifica a disponibilidade, a composição das listas e as respostas HTTP de teste. Os comandos de troca e os eventos vêm do player. Os valores de posição e de espera são amostras. As repetições em ordem invertida investigam o efeito da ordem, sem tamanho amostral para estimar frequência na TV.

### Troca de fonte com a posição conhecida pelo gerador

D e E usam o código da C27. O gerador conhece o instante exato da cena pela instrumentação. Ele pôde fornecer uma indicação de início via `EXT-X-START`, inclusive em situações deliberadamente desfavoráveis. Esse é um teste do efeito de conhecer a posição. O player em uso normal não recebe o relógio de referência do ensaio. Nenhum comparador experimental foi ligado nessas trocas.

| Condição em B | Desvio da primeira imagem amostrada em reprodução | Do comando à ativação | Espera amostrada depois de ativar |
|---|---:|---:|---:|
| Início normal, uma variante | −41,962 e −41,839 s | 1,675 e 2,036 s | Nenhuma |
| Início normal, duas variantes | −41,743 e −42,165 s | 2,500 e 1,380 s | Nenhuma |
| Posição exata com cerca de 3 s publicados depois dela | +0,665 e +0,300 s | 4,307 e 3,321 s | 1,319 e 9,349 s |
| Posição exata após a primeira atualização, quatro ensaios | +0,173 a +0,508 s | 10,347 a 10,510 s | Nenhuma em 18,4 a 18,5 s |
| Primeira atualização sem posição | −26,971 s | 7,642 s | Nenhuma |
| Indicação incorreta por um bloco | −14,602 s | 10,388 s | Nenhuma |
| Posição exata com 32,726 s já publicados à frente | +0,277 s | 3,274 s | Nenhuma em 25,651 s |

**Resultado.** Nos quatro controles o recuo ocorreu sem 404 e sem erro fatal. Três tampouco tiveram erros de carga. No quarto, o Media3 registrou dois avisos de manifesto sem código HTTP. No conjunto D/E houve nove eventos de erro de carga com status nulo. O mesmo recuo com e sem esses eventos enfraquece a hipótese de que sejam necessários para produzi-lo.

Perto do fim, a menor reserva em reprodução caiu a 193 e 220 ms. Nas quatro rodadas em que o servidor reteve a primeira resposta até uma publicação real, a menor reserva ativa ficou acima de 12,9 s. O preço foi uma interrupção de mais de dez segundos ao trocar. Uma espera limitada a cerca de 1,2 s não alcançou a publicação e voltou a produzir recuo de 42,117 s. Em outra simulação, o alvo estava 27,016 s além do fim. O gerador omitiu a indicação inválida e a amostra de B ficou 72,061 s atrás. A contraprova com partes comuns de 3,003 s confirmou a transferência já existente e ficou +0,638 s em relação ao comando.

**Manter A em reprodução enquanto B se prepara.** Das sete trocas sem indicação, contando as três históricas, a reconstrução pelos pedidos iniciados a tempo acertou cinco. Nas outras duas, o bloco necessário ainda não tinha sido pedido. Há outra limitação independente. No [modelo de relógio](C28/data/margens.csv), se A continuar a 1× sem pausas, cada avanço de 15,015 s em B é acompanhado de 15,015 s de avanço da cena. A maior margem teórica na publicação fica entre 10,199 e 11,467 s, mesmo com rede instantânea. No controle K, a margem sobe para 10,424 s e volta a cair a cada ciclo. Esperar mais atualizações não acumula os 31,5 s exigidos pela C27. Isso vale para o relógio dessas fontes simuladas. A troca com dois players reais rodando juntos não foi testada.

[16 trocas e tempos](C28/data/borda-android.csv) · [Posições e superfície](C28/data/trocas.csv) · [Simulação com A em movimento](C28/lab/margem.py)

### Uma segunda cópia do bloco estava disponível

Nos ensaios F e N o player era o da C27. As alternativas do gerador, quando funcionavam, tinham os mesmos bytes, áudio, timestamps e resolução. Uma solicitação de mídia ao bloco 70 designa o intervalo sintético de 70 a 74. Pode envolver endereços ou variantes diferentes.

| Condição | Reserva na falha de carga | Erros fatais | Do primeiro erro ao avanço conjunto | Amostras no bloco |
|---|---:|---:|---:|---:|
| Uma origem indisponível | 8,328 s | 3 | 24,713 s | 0 |
| Outra variante disponível | 14,616 s | 1 | 3,459 s | 111 |
| Duas variantes indisponíveis | 14,546 s | 3 | 24,957 s | 0 |
| Novo endereço válido na mesma sequência | 8,582 s | 1 | 2,744 s | 114 |
| Novo endereço também indisponível | 8,279 s | 3 | 24,210 s | 0 |
| Duas instruções curtas do servidor, quarto pedido disponível | Carga recuperada | 0 | Sem erro fatal | 114 |
| Mesmas instruções, objeto ausente | 10,713 s | 3 | 24,049 s | 0 |

Na troca de endereço, o servidor publicou a substituição em 39,157 s. O erro da carga chegou em 39,207 s. O reparo local foi cancelado. O primeiro fatal veio em 47,685 s e o primeiro pedido da nova URL em 49,728 s. O servidor registrou o envio da lista. Esse evento não demonstra que o leitor havia validado a substituição naquele instante. Aceitar qualquer URL nova seria arriscado.

No caso de duas variantes com cópia válida, houve dois pedidos à rota 1, falha fatal, novo pedido à rota 1 e só então um sucesso na 2. Mais adiante o bloco foi pedido novamente nas duas rotas. Um pedido repetido na rede não prova repetição na tela.

### Por que o Media3 pode manter uma variante com erro

O projeto usa o [AAR HLS local](../../../app/build.gradle.kts) com SHA-256 `826cbaddd86d9ff5165db4bbf7e0951490533351152bfff34e98e61b9b5f5119`. Executei os métodos reais `getNextMediaSequenceAndPartIndex` e `shouldForceKeepCurrentTrackSelection` em 24 combinações controladas. O [teste JVM](C28/lab/Selecao.kt) simula o rastreador da lista, monta os pontos de leitura e fornece os dois campos de `android.util.Pair`. Ele não lê o estado interno da TV.

- Sem declaração de independência e com bloco anterior, a troca propôs o 65 em vez do 70. Se a posição lida passou do início do 65, mesmo por 1 µs, a proteção indicou manter a seleção atual. No limite exato ou antes dele, não indicou retenção.
- Sem bloco anterior ou com `EXT-X-INDEPENDENT-SEGMENTS`, o destino calculado foi o 70. A mesma proteção não reteve a troca.

Essa proteção evita voltar a material já consumido. Removê-la para contornar o 404 pode produzir justamente a repetição que queremos evitar. A [RFC 8216, seção 4.3.5.1](https://www.rfc-editor.org/rfc/rfc8216#section-4.3.5.1) atribui um significado técnico à independência dos segmentos. O teste variou a declaração no servidor de laboratório com mídia decodificável separadamente. O aplicativo não deve inventar essa propriedade para uma transmissão externa.

### Uma troca pode pular uma cena sem gerar erro fatal

O teste em ordem invertida I/O manteve a mídia e variou a declaração de independência e o tempo de resposta do 404. A intensidade desses atrasos foi determinada pelo servidor de teste. A janela efetivamente publicada e a posição lida dependem da execução. É preciso verificar as duas antes de comparar os resultados.

**Ocorrência que motivou a contraprova.** Na [primeira execução do grupo I](C28/data/incompleto-I.txt), o segundo caso completou 87,155 s de medição. O bloco 70 estava disponível na rota 2 e indisponível na 1. A lista que levou ao erro começava no 25. Quando a rota mudou, a lista já começava no 30. A declaração de independência foi lida pelo Media3. O servidor recebeu um pedido direto ao 75 na rota 2, sem pedido ao 70 nessa rota.

| Relógio do servidor | Observação |
|---|---|
| 23,253 s | Pedido do bloco 70 na rota 1 |
| 32,343 s | HTTP 404, reserva amostrada de 14,629 s |
| 32,432 s | Janela avançou do bloco 25 para o 30 |
| 32,751 s | Rota 2 serviu o bloco 75 |
| 47,191 s | Imagem numerada 5038 |
| 47,324 s | Imagem numerada 5403 |

Em 133 ms de relógio, o número da imagem avançou 365 quadros, cerca de 15,22 s. O intervalo de 5040 a 5399 é o bloco 70 de 15,015 s. A ausência do pedido correspondente reforça a evidência da perda. O ensaio registrou **zero fatais, zero novas tentativas e nenhum congelamento longo**. Contar apenas reinícios teria classificado essa troca como bem-sucedida.

O terceiro caso, `hole-early`, excedeu o prazo de inicialização antes da injeção de qualquer 404. A última leitura indicava player pronto, primeiro quadro renderizado, áudio e vídeo selecionados e nenhuma mensagem de erro. A condição de início também exigia reprodução ativa e a URL esperada. O registro não indica qual parcela falhou. Não atribuo a causa à máquina nem ao aplicativo. Os dois casos completos dessa tentativa estão preservados em separado. Eles não entram no total da série principal. O [job original](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50816576410/job/156828750908) e os [resultados da primeira tentativa](C28/data/actions-primeira.csv) permitem conferir o ocorrido.

**Contraprova em O.** A ordem inversa produziu o mesmo início de janela para o pedido com erro e o primeiro pedido alternativo, no bloco 30. Nos quatro casos com cópia válida, o erro ocorreu antes de a imagem chegar ao início do bloco precedente. Todas as quatro cargas recuperaram o bloco 75 sem erro fatal em 338 a 654 ms após o primeiro 404. Sem a declaração de independência, o player pediu antes o 70 e em seguida o 75. Não houve recuo dos marcadores amostrados na travessia desses blocos. Nas duas execuções com declaração de independência, pediu o 75 diretamente. Quando as duas rotas falharam, houve dois fatais e zero amostras no bloco. Portanto a declaração não é necessária para a recuperação nem garante continuidade.

**Repetição do grupo I sem mudar a revisão nem os prazos.** Os cinco cenários do [novo job](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50816576410/job/156842594039) terminaram. O desvio reapareceu em `hole-flag`. Desta vez o salto foi de 5038 para 5401 em 125 ms. Com o 70 indisponível nas duas rotas, o mesmo tipo de salto também ocorreu. A indisponibilidade da cópia sequer foi consultada antes de avançar para o 75.

| Grupo I final, falha no 70 | Início da janela no pedido com falha e no primeiro alternativo | Primeiro pedido alternativo | Fatais | Amostras no 70 |
|---|---|---|---:|---:|
| Resposta lenta sem declaração | 25 → 35 | 70, após erro fatal | 1 | 117 |
| Resposta lenta com independência | 25 → 30 | 75 | 0 | 0 |
| 404 em 355 ms, sem declaração | 25 → 25 | 65, depois 70 | 0 | 116 |
| 404 em 355 ms, com independência | 25 → 25 | 70 | 0 | 117 |
| Resposta lenta com independência, as duas cópias ausentes | 25 → 30 | 75 | 0 | 0 |

Ao receber o erro rápido, a última imagem estava mais de sete segundos antes do começo do bloco 65. No caso lento sem independência, já estava 459 ms dentro dele. Trata-se de uma aproximação pela imagem amostrada. A posição de leitura interna do extrator pode estar adiante. Nos casos rápidos, o pedido da cópia do 70 chegou 86 e 82 ms após o 404. A separação por tempo de resposta também alterou a janela observada. A experiência isolada na JVM abaixo separa esse efeito.

### O relógio da primeira lista alternativa

Investiguei por que o primeiro pedido na variante alternativa pôde buscar o bloco seguinte. Além do seletor, executei o método `getLatestPlaylistSnapshot` do `DefaultHlsPlaylistTracker` do AAR do projeto, em [30 condições controladas](C28/data/relogios.csv). A lista principal começava no bloco 25. A lista da alternativa começava no 25, no 30 ou no 35. As duas publicavam o 70. O bloco anterior era o 65, com leitura parametrizada em 417 ms depois de seu início. Os números são identificadores do gerador. A [RFC 8216, seção 6.3.2](https://www.rfc-editor.org/rfc/rfc8216#section-6.3.2) não permite pressupor que números iguais representem a mesma mídia em listas distintas.

| Informação disponível, com segmentos independentes | Alternativa inicia no 25 | No 30 | No 35 |
|---|---:|---:|---:|
| Primeira lista sem relógio comum | 70 | 75 | 80 |
| Lista anterior da própria alternativa com sobreposição e tempo alinhado | 70 | 70 | 70 |
| Horário de programa correto em ambas | 70 | 70 | 70 |
| Horário da alternativa atrasado um bloco | 75 fora da lista | 75 | 75 |
| Horário da alternativa adiantado um bloco | 65 | 65 | 65 |

Na primeira carga, sem histórico dessa rota e sem horário de programa, o rastreador reutilizou o instante inicial da lista principal. Quando a lista alternativa já havia avançado um bloco, o início foi estimado 15,015 s antes da posição real. O próximo pedido calculado caiu no 75. Com dois blocos de diferença, caiu no 80. Sem independência, a proteção reteve a seleção nas quinze condições desse experimento. Isso explica como um mecanismo que evita repetição e um mecanismo que permite troca podem ter efeitos diferentes diante de um desalinhamento.

O resultado reproduz o destino observado no emulador com entradas controladas. O teste da JVM não prova que todos os campos internos do emulador tinham esses valores. Também não prova que um relógio informado por dois provedores diferentes seja confiável. Uma lista anterior correta foi fornecida diretamente na bancada. Não se implementou consulta antecipada de todas as variantes. A segurança de usar um histórico real depende de sua atualidade, da referência temporal e do conteúdo das faixas.

[Comparação de relógios](C28/lab/Relogios.kt) · [Seleção e retenção](C28/data/selecao.csv) · [Primeiro pedido em outra rota](C28/data/variantes.csv)

### Quando o bloco só volta na publicação seguinte

No cenário `hole-next`, o servidor manteve o endereço e os bytes. Ele devolveu `Retry-After: 2` no segundo 404. O terceiro não continha instrução de espera. Só um avanço posterior da lista podia liberar o conteúdo. Cada versão teve duas rodadas com retorno, uma ausência permanente e uma pausa. Na tabela, o relógio parte da resposta do terceiro 404 no servidor de teste. A reserva é a última leitura disponível quando o servidor recebeu o quarto pedido do bloco, inclusive quando o pedido veio de uma nova preparação.

| Versão e rodada com retorno | Até o quarto pedido | Reserva nesse pedido | Fatais | Novas tentativas | Maior intervalo observado sem avanço conjunto |
|---|---:|---:|---:|---:|---:|
| C27 Q1 | 22,598 s | 0 | 1 | 1 | 3,313 s |
| C27 Q2 | 24,707 s | 0 | 1 | 1 | 3,176 s |
| Ampla S1 | 1,672 s | 17,517 s | 0 | 0 | 0,352 s |
| Ampla S2 | 2,397 s | 16,948 s | 0 | 0 | 0,333 s |
| Restrita Y1 | 1,936 s | 9,484 s | 0 | 0 | 0,472 s |
| Restrita Y2 | 2,096 s | 18,015 s | 0 | 0 | 0,410 s |

Os dois controles Q terminaram a carga com 19,187 e 20,851 s de reserva. A publicação seguinte chegou 1,288 e 1,774 s depois do terceiro erro. O quarto pedido veio apenas na reabertura. Y1 e Y2 reagiram à publicação em aproximadamente 94 e 35 ms, respectivamente, pelos horários de envio da lista e entrada do pedido no servidor. Houve 96 e 97 amostras no trecho e nenhum aumento do contador de tentativas. Y1 atingiu o bloco 70, Y2 e os controles Q atingiram o 75. Os tempos e a reserva inicial variam entre máquinas, portanto as rodadas não são cópias exatas da mesma sessão.

**Contraprova de continuidade.** Em Y2, perto da saída do trecho, a superfície indicou os números 5744, 5765, 5756, 5761 e 5766. O recuo aparente de nove quadros corresponde a cerca de 375 ms. A primeira amostra já fora do trecho teria escondido esse resultado se a análise parasse nela. Mantive uma coluna de retornos observados até um segundo após o limite. Houve leituras de número decrescente também nos controles. O registro não distingue erro de amostragem, descarte de quadros e recuo real exibido na tela. As duas recuperações sem fatal não comprovam a preservação de todos os quadros ou o sincronismo labial.

**Arquivo que nunca voltou.** Q, S e Y tiveram três fatais, três tentativas novas, duas recriações e zero amostras do trecho, com avanço conjunto após 24,520, 24,252 e 24,378 s. Contando também as reaberturas, houve cinco, sete e sete respostas 404. Na fase inicial a nova observação pode acrescentar um pedido improdutivo. O limite de quatro se aplica à carga local. O orçamento total por incidente continua um problema separado. Nas três pausas, não houve novo pedido do bloco depois do comando durante cerca de 6,5 s de observação.

[Pedidos, reserva e pausa](C28/data/segmentos-android.csv) · [Tempos e quadros](C28/data/segmentos.csv) · [Passagem e vizinhança](C28/data/passagem.csv)

### O que recomendo desenvolver e o que fica fora

1. **Segmento que volta após uma publicação.** A espera restrita merece um protótipo com métricas antes da distribuição. Conservar uma só carga, o teto de quatro pedidos, a reserva para transferência, a mesma identidade de segmento e o cancelamento imediato. Comparar a travessia real do trecho em mídia longa, sob variação de rede, mudança de áudio, pausa e troca. Não aplicar essa espera ao VOD fechado, a conteúdo protegido, partes LL-HLS ou rendições adicionais.
2. **Ausência persistente.** Consolidar as tentativas do mesmo incidente sob o coordenador existente. Investigar se a primeira resposta de mídia autorizada pode alimentar a retomada antes de preparar outro player. Manter uma saída de erro recuperável quando não houver conteúdo. O objetivo é impedir reconstruções sem dados. Bloquear a URL definitivamente, sondar todas as variantes ou saltar para a cena seguinte pode privar o usuário de conteúdo recuperável.
3. **Troca de variante ou de fonte.** Exigir correspondência temporal e de conteúdo para transferir a posição. Revalidar a reserva e o avanço do áudio e da imagem no instante efetivo da troca. Verificar se o primeiro segmento do destino cobre o instante esperado antes de abandonar uma rota ainda útil. Se faltarem provas, manter o comportamento da C27 e registrar o motivo. Preservar a ordem manual de trocar, pausar, retroceder ou sair. Não impor correção de 42 s, espera longa, troca de trilha ou redução de qualidade.
4. **Critério de aceitação.** A ausência de erro fatal precisa vir acompanhada de cobertura do trecho correto, ordem dos quadros, áudio correspondente, manutenção das trilhas e ausência de atraso desproporcional. Os casos com conteúdo definitivamente removido devem ser reportados separadamente. Nenhum algoritmo reproduz fielmente uma cena cujos dados não estejam disponíveis em alguma fonte equivalente ou já armazenados.

## 5. Método, limites e reprodução

O aplicativo distribuído continua na [tag da C27](https://github.com/maurotrindade77/NuvioTV-Plus-/tree/tcl-p755-candidato-27), revisão `b0943a8edb836b53f328e9374063fb41e36d2734`. O trabalho da C28 ficou na instrumentação da TV, nos experimentos de laboratório e na documentação. A comparação com a tag não mostra alteração em `app/src/main` ou no Gradle do aplicativo. Não alterei o Mobile, os certificados ou os instaladores. Não houve publicação de uma candidata C28.

- **Local.** Os [121 testes](C28/data/local.csv) passaram com a C27. O conjunto foi executado também com cada cópia experimental carregada antes das classes do app na JVM. A espera ampla falhou em `persistentFailureEndsAndTheNextTaskCannotReplenishItsBudget`. A restrita passou nos 121, sem aumentar o prazo da asserção. O simples vencimento da espera não autoriza um quarto pedido. O código experimental está apenas nos arquivos [amplo](C28/lab/espera.diff) e [restrito](C28/lab/restrita.diff).
- **HTTP.** Foram 25 condições de carga por versão, 75 observações na rodada ampliada. As primeiras 21 condições repetiram os resultados funcionais da rodada piloto. As quatro últimas verificaram o caso em que uma atualização natural já tinha autorizado o terceiro pedido, sem instrução do servidor. Com nova publicação posterior, a espera ampla teve mais um sucesso que a restrita, ao custo da regressão descrita. No caso sem publicação seguinte, a ampla consumiu cerca de quatro segundos adicionais. Os tempos de uma origem local não medem latência de CDN.
- **Mídia de referência.** A lista de hashes da mídia numerada tem SHA-256 `39c10e4017b6fabc386febb703b0d7f0ed3840a628af8f271c66e9db8b0765b1`. Decodifiquei dez blocos com FFmpeg, verificando 3.600 quadros consecutivos e 50 tons AAC. Na escala de 90 kHz do TS, o desvio entre o fim calculado e o próximo início foi de até uma unidade no vídeo e zero no áudio. São medições dos bytes do gerador. A tela da TV e o sincronismo labial são verificações distintas.
- **Amostragem.** Posição ativa é a primeira leitura numerada da superfície de B a partir da primeira observação do player em reprodução. Um valor positivo inclui o avanço entre as leituras. Os tempos de ativação incluem a troca. Uma leitura em buffering não corresponde necessariamente a uma interrupção distinta. O avanço conjunto é inferido de contadores de saída de vídeo e áudio. As máquinas virtuais podem ter desempenho diferente.
- **Dispositivo físico.** Sem acesso à P755 física, à CDN ou às fontes originais dos canais. As conclusões não atribuem o defeito ao BestCine ou à rede do usuário. Não medem CPU, Dolby, HDR, 4K, passthrough, sincronismo labial ou consumo na TV. A confirmação por TS exige material coincidente, sem mudança de empacotamento interno, criptografia, outra edição ou descontinuidade. Um conteúdo reencodado pode ser visualmente o mesmo e não gerar correspondência.
- **Diagnóstico útil na P755.** Para distinguir uma troca manual de uma recuperação automática, bastam hora, canal, origem e destino, sessão, tentativas e se houve pausa ou recuo manual. Em falha, registre a reserva, os códigos e se o áudio também repetiu. Uma gravação mostrando a cena antes do comando e a retomada ajuda. Não inclua endereços de mídia, chaves ou tokens.

### Rastreabilidade dos ensaios de TV

| GitHub Actions | Revisão | Conteúdo |
|---|---|---|
| [50812833788](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50812833788) | `3cd63ce30` | D/E, 16 trocas. F/N, 8 incidentes |
| [50813663494](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50813663494) | `3faa57d5e` | Q, 4 controles. S, 4 ensaios de espera ampla |
| [50816576410](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50816576410) | `ff991c98b` | I/O, 10 testes entre variantes. Y, 4 testes de espera restrita |

Os grupos principais com prefixo `C27` usam o comportamento de produção da tag. `OBS-S` e `RESTR-Y` aplicam uma única alteração temporária no leitor de segmentos em runners de teste. A coluna `politica` identifica o roteiro de operação do player, inclusive a pausa `hold`. A versão do leitor é identificada pela coluna `ensaio`. O sucesso de um job significa que o protocolo do ensaio foi concluído, mesmo nos casos em que uma falha foi induzida e esperada.

[Jobs e revisões](C28/data/actions.csv) · [Artefatos e hashes](C28/data/android.csv) · [Eventos sintéticos](C28/data/eventos.csv) · [Métricas por ensaio](C28/data/execucoes.csv) · [Passagens pelos trechos](C28/data/passagem.csv) · [Erros e retomadas](C28/data/reaberturas.csv)

### Conferência independente

Para recalcular as tabelas preservadas, use Python 3.11+ sem `-O` na raiz do repositório. No pacote para download, use `d=.` e `lab=C28/lab`. As duas verificações offline dispensam conta GitHub. A segunda verifica também as tabelas históricas da C27.

```bash
d=docs/optimization/tcl-p755
lab="$d/C28/lab"
python3 -B "$lab/verificar.py"
python3 -B "$d/C27/validacao/lab/checar.py" "$d/C27/validacao/data"
```

Os comandos a seguir são opcionais e usam a árvore completa do projeto, JDK 17, SDK Android, Gradle do repositório, Kotlin do cache Gradle, FFmpeg e NumPy. A execução usa a mídia sintética de teste. Os scripts não fazem consultas a fontes de mídia do usuário. `baixar.py` requer acesso ao repositório e artefatos do Actions ainda disponíveis. No ZIP, a mídia `timeline.zip` pode ser descompactada em `$work/study-timeline` dispensando o download para o laboratório local.

```bash
work=$(mktemp -d)
python3 -B "$lab/baixar.py" "$work"
python3 -B "$lab/agrupar.py" "$work"
python3 -B "$lab/android.py" "$work/data"
python3 -B "$lab/incidentes.py" "$d/C27/validacao/data" "$work/data"
python3 -B "$lab/identidade.py" "$d/C27/validacao/data" "$work/study-timeline" "$work/data"
python3 -B "$lab/margem.py" "$work/data"
python3 -B "$lab/passagem.py" "$work/data"
python3 -B "$lab/decodificar.py" "$work/study-timeline" "$work/data"
bash "$lab/gradle.sh" "$work/jvm"
bash "$lab/http.sh" "$work/jvm" "$work/study-timeline"
bash "$lab/borda.sh" "$work/jvm" "$work/study-timeline"
bash "$lab/rotas.sh" "$work/jvm" "$work/study-timeline"
bash "$lab/selecao.sh" "$work/jvm" "$work/study-timeline"
bash "$lab/relogios.sh" "$work/jvm" "$work/study-timeline"
python3 -B "$lab/regressao.py" "$work/jvm" espera
python3 -B "$lab/regressao.py" "$work/jvm" restrita
```

A comparação do modo `espera` confere a ocorrência da regressão conhecida. Os scripts aplicam os diffs em cópias temporárias. O modo restrito foi testado na JVM e em uma cópia descartável FullDebug para o emulador. Nada nesse procedimento altera a tag da C27.
