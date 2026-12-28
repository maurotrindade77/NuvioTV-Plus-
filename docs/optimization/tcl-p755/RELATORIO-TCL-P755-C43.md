# NuvioTV Plus para TCL P755 · C43

## O que muda para quem assiste

A C43 trata três situações distintas na troca de fontes HLS ao vivo. Conservar a identificação da cena permite verificar a volta imediata. Aguardar uma leitura já iniciada permite decidir antes de exibir um trecho errado. Quando só existe evidência depois que a transmissão avançou, o espectador pode pular parte do trecho repetido. As três situações exigem evidências diferentes.

Para esportes, com a origem saudável, prefira **Verificar antes de trocar**. A C42 já permite manter a fonte atual quando a consulta falha. **Trocar de fonte** continua sendo uma escolha direta e pode mudar de cena. Um canal com a mesma identificação pode ter cortes, inserções locais, atrasos ou transcodificação diferentes. Em uma falha, a prioridade permanece recuperar a própria fonte. O caminho automático continua disponível quando a origem não consegue se recuperar.

## Base e histórico relevante

- A [C31](RELATORIO-TCL-P755-C31.md) e os testes de dezembro na P755 documentaram estabilidade prolongada na mesma fonte. O diagnóstico exibido para a sessão de 22/12 registrou 1 h 28 min 27 s assistidos, sem esperas após iniciar. Isso mede reprodução contínua. A medição de bytes por sessão inclui o carregamento e as pausas.
- A [C35](RELATORIO-TCL-P755-C35.md) priorizou a recuperação da mesma origem. No relato físico da ESPN, o seletor continuou na fonte 01. O aplicativo de comparação passou para 03. Os rótulos observados não identificam por si só as URLs ou o caminho interno da recuperação.
- As entregas até a [C38](RELATORIO-TCL-P755-C38.md) trataram o próximo episódio, a navegação durante as buscas, a limpeza de diagnósticos, a atualização do progresso, o retorno à fonte anterior e a verificação de reinícios. O trabalho da C43 ficou restrito ao código de produção de continuidade HLS, à versão e aos testes.
- A [C40](RELATORIO-TCL-P755-C40.md) e a [C41](RELATORIO-TCL-P755-C41.md) forneceram a linha do tempo de referência, a comparação de segmentos e a decisão antes dos renderizadores. A [C42](RELATORIO-TCL-P755-C42.md) acrescentou a verificação opcional e o salto manual parcial. O controle binário é a tag **tcl-p755-candidato-42**, versão 1127. A branch de trabalho foi atualizada até o relatório posterior, `4f68ca87e`.
- Foram usados o relato transferido na conversa, os relatórios, os testes, os artefatos preservados no Actions e o APK público da C42. O TXT de transferência C42 → C43 mencionado na conversa não estava entre os anexos disponíveis.

## Investigação

### Por que aparecem cerca de 42 segundos na ida

Nos testes sintéticos há segmentos de 3,003 s na fonte A e blocos de 15,015 s na B. A posição de uma janela é relativa ao início daquela publicação. A comparação usa uma linha do tempo contínua com marcadores visuais. Na ida próxima à borda, o ponto equivalente ficava a cerca de 2,9 s do fim da janela de B. O ponto padrão ficava 45,045 s atrás desse fim. A diferença de aproximadamente 42,1 s explica a maior parte da repetição.

A reserva mínima de segurança nesse destino é de 31,5 s, calculada com duas durações-alvo de 15 s e mais 1,5 s. Mesmo que a posição fosse conhecida, faltariam cerca de 28,6 s de reserva para usá-la naquele momento. Essa margem de segurança na troca é independente do buffer inicial de 5 s configurado na TV. Somar 42 s por padrão poderia avançar indevidamente o conteúdo ou forçar uma posição que ainda não foi publicada.

O controle histórico `joint-healthy` contém mais de uma variante. O player continua recusando um reposicionamento com base em uma variante que o seletor adaptativo possa substituir. Por isso a simulação adicional de salto manual, com uma única variante, precisa ser analisada separadamente.

### Por que o retorno pode avançar

Na volta de B para A, um bloco pode ter sido repartido em cinco segmentos. Uma janela com vinte segmentos de duração igual admite dezesseis conjuntos contíguos de cinco. No retorno direto sem consulta, relógio comum ou outra evidência inequívoca, o primeiro pedido normal pode começar bem depois da cena desejada. Os ensaios anteriores registraram +36,41 s na volta direta e +45,17 s depois da ida e volta. Uma igualdade de duração, o número da sequência, a posição relativa, o nome da fonte ou um PTS isolado não autorizam pular para um grupo.

Encontramos uma perda adicional de informação em `HlsLiveOverlap.begin`. Quando o leitor de partições atendia à ida, o corpo completo de B podia deixar de entrar no histórico da nova sessão. A busca de equivalência na volta precisava justamente desse corpo. A C43 aproveita a mesma passagem dos bytes para calcular o resumo SHA-256 completo e capturar o PTS de vídeo no início. Mantém o limite de 2 MiB por corpo capturado e até 24 registros. O recurso fica vinculado à janela, à geração e à identidade do segmento. Não há pedido extra de mídia nessa captura. A comparação exige uma leitura completa. Uma captura pode representar um segmento diferente do esperado, por isso a prova de igualdade continua obrigatória na volta.

### Por que houve uma volta de −5,21 s na C42

Os artefatos [da primeira execução](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52151954714) e [da repetição](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52157600882) contêm relógios distintos para evidências do servidor e do player. Reconstituímos os intervalos entre pedidos no próprio relógio do servidor.

| C42 em ba-proof | Instantes relativos do pedido 55 ao 59, em ms | Maior intervalo | Estado | Deslocamento visual |
|---|---|---:|---|---:|
| Execução inicial | 0, 120, 734, 1.112, 1.408 | 614 ms | PARTIAL, abertura NONE | −5,21 s |
| Repetição | 0, 192, 464, 552, 611 | 272 ms | MATCH, abertura NONE | +0,17 s |

A primeira leitura é compatível com a perda da oportunidade de confirmação no caminho passivo de 800 ms e 400 ms sem progresso. Esses tempos do servidor não informam a conclusão de cada corpo no cliente. A notificação de avanço da janela no aplicativo veio depois da retomada conjunta na primeira execução. Não é possível atribuir a ela, isoladamente, a causa do recuo. Na repetição, o primeiro marcador de superfície ainda indicava cerca de 6 s de recuo antes da estabilização. Por isso o ponto de decisão importa tanto quanto a posição final.

## Como a C43 decide

**Retorno manual com início normal já alinhado.** Sem consulta prévia, o player só pode reter as primeiras amostras quando há uma única lista elegível, o relógio de programa coincide, o conjunto é único e completo na publicação, há reserva e o início padrão já coincide com o primeiro segmento desse conjunto. O relógio apenas restringe a busca. O primeiro pedido continua na posição padrão. A C43 exige o SHA-256 do conjunto completo, em ordem, antes de liberar áudio e vídeo em uma posição diferente. Uma mudança de janela exige os mesmos identificadores, relógio compatível e margem suficiente. Um avanço válido da janela atualiza a posição relativa.

**Limites.** Nesse caminho específico, o prazo total é 2.200 ms desde a decisão de leitura, com no máximo 850 ms até o primeiro corpo completo ou entre conclusões. O limite de 850 ms cobre o intervalo observado de 614 ms com folga. Os 2.200 ms acomodam o padrão de 1.408 ms quando a leitura começa a tempo. São parâmetros experimentais sujeitos a validação física. Um corpo atrasado não renova uma prova vencida. Na falha, o período libera a posição padrão, respeita um comando do usuário e impede uma segunda correção automática ao ficar pronto. O limite não determina o tempo total de abertura de um canal.

**Verificação explícita e recuperação.** Não houve ampliação do prazo de 1.600 ms da consulta da C42, nem redução da reserva de 800 ms na confirmação, dos limites de requisições ou das restrições de origem. A retenção adicional não se aplica à recuperação automática, ao conteúdo sob demanda ou a uma tentativa com consulta vencida. Não há busca tardia automática para acertar uma cena.

**Pular trecho repetido.** O novo caso exige um par na cauda de um bloco de B que corresponda a dois corpos completos de A, mais o começo do bloco seguinte de B igual ao corpo seguinte de A. São três verificações de conteúdo. Exige também relógios de vídeo coerentes e todos os blocos restantes observados na janela atual. A coleta adicional se limita a seis leituras elegíveis e 60 s na mesma geração. A opção continua manual. A cada uso o app exige uma sessão válida, transmissão ativa, benefício de pelo menos 2 s e reserva de segurança. O ponto fica dentro do trecho provado e nunca além da cena de origem. Se a reserva só permitir recuperar parte do trecho, ainda pode restar uma pequena repetição.

## Comparativos locais

A [verificação dos CSVs e das posições](C43/validacao/local/resumo.json) é reproduzível. As medições abaixo têm objetivos diferentes e não devem ser somadas como sessões de TV.

| Exercício | Resultado |
|---|---|
| Testes rápidos JVM da C40 à C43 | 30 aprovados. O teste de data inicialmente precisou de milissegundos explícitos na entrada JVM, e uma posição de teste de margem foi ajustada para ficar realmente fora da reserva. |
| Histórico | 120 referências PTS, 260 casos da C40 e 528 da C41 iguais às referências |
| HTTPS local | 48 consultas, 15 confirmações corretas, 4 rejeições por bytes alterados, 16 por variante ou endereço, 9 por tempo e 4 por conteúdo mutável. Máximos de 10 chamadas e 1.262.968 bytes de consulta. |
| Ida com segmentos agrupados | Mesmas decisões nas 140 combinações em C42 e C43. Nas 22 idas com correspondência, 0 de 22 capturas completas disponíveis na C42 para voltar imediatamente e 22 de 22 na C43. |
| Volta dessas 22 idas, com cinco condições por ida | Na C42 faltou origem nas 110 combinações do ensaio. Na C43 houve 22 confirmações diretas e 22 após avanço da janela. Os outros 66 casos foram recusados por cancelamento, expiração ou alteração dos bytes. |
| Cadência do retorno | 512 combinações. 80 confirmações nas posições esperadas e 432 rejeições seguras, sendo 200 por prazo, 144 por alteração, 48 por cancelamento e 40 por conteúdo divergente. |
| Limite entre blocos | 24 ofertas previstas em 24 casos válidos, 16 exatas e 8 parciais. Nenhuma oferta nos 168 controles negativos. |

O [estudo de tempo](C43/validacao/local/cadencia.csv) usa os dois ritmos registrados, quatro conjuntos de segmentos, oito atrasos até o primeiro corpo e oito condições. Os intervalos observados entre pedidos foram usados como entradas de um relógio virtual. Com o ritmo de 1.408 ms, 791 ms iniciais permitem confirmar aos 2.199 ms e 792 ms levam à expiração aos 2.200 ms. Mesmo no ritmo de 611 ms, atingir 850 ms sem o primeiro corpo impede a confirmação. Isso documenta o limite da solução.

Na [simulação de salto](C43/validacao/local/fronteira.csv), o comando foi avaliado em três publicações sucessivas. Na abertura e após um avanço da janela, o destino ainda estava sem reserva. Após dois avanços, simulando o comando aos 23 s, o ganho variou de 19,142 a 20,575 s, com mediana de 19,542 s. A repetição **restante a partir do acionamento** foi de 0 a 867 ms. O tempo já repetido antes do comando permanece. A menor reserva foi 31,5 s. São posições de modelo com a mídia sintética de uma única variante. A disponibilização, o foco e o resultado audiovisual do botão na televisão ainda precisam ser medidos.

## Player Android e atualização

Os [testes no emulador Android TV](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52195555949) usaram a C42 e a C43 na mesma rodada, com API 36 e x86_64. O [detalhamento](C43/validacao/testes.json) inclui nomes e hashes dos resultados. As versões reais para a TV seguem ARM de 32 bits.

| Verificação | Resultado |
|---|---|
| FullDebug | 4.261 aprovados e 1 ignorado, o teste externo de taxa de quadros de um MP4 sem extensão |
| FullRelease | 884 aprovados, sem omissões na seleção de distribuição |
| Comparação por nome e ocorrência | Os 4.255 e 878 aprovados na C42 foram preservados. Seis casos novos em cada suíte. |
| Interface Android TV | 98 de 98, incluindo navegação com busca em andamento, diálogos, retorno a uma fonte e painéis em duas resoluções |
| Atualizar, reabrir e reiniciar | 6 de 6 com políticas BLOCK, ASK e ALLOW e DNS ligado e desligado. Três perfis por cenário. O motivo de saída foi NONE nas seis verificações. |
| Temporizador | Escalas 0, 0,5 e 1 sem incidentes registrados nos reinícios |
| ExoPlayer isolado | [Pré-verificação](C43/validacao/c41-return.txt) e [início natural](C43/validacao/c43-return.txt) aprovados com controles de expiração |

Nos testes isolados com o ExoPlayer, a posição exigida na confirmação foi de 15.322 ms após a leitura dos cinco segmentos. Para a C43 com início natural, injetamos na decisão o padrão de 1.408 ms da primeira C42 e verificamos também o caso expirado, que manteve o início natural de 9.009 ms. Essa avaliação usa o carregador real com entradas locais e tempo lógico. O ensaio completo a seguir mede a execução real no emulador.

### O que apareceu na primeira imagem e depois da retomada

| Retorno ba-proof | C42 | C43 |
|---|---:|---:|
| Entre os primeiros pedidos dos segmentos 55 e 59 | 692 ms | 301 ms |
| Primeira superfície em relação ao quadro antes da troca | −6,131 s | +0,375 s |
| Após o avanço conjunto de áudio e vídeo | +0,292 s | +0,375 s |
| Tempo até a primeira superfície | 922 ms | 1.702 ms |
| Tempo até o avanço conjunto | 1.607 ms | 1.702 ms |

A C43 registrou `natural=true`, `reverse=MATCH` e `open=CONFIRMED`. A imagem provisória cerca de seis segundos atrás não apareceu nesta execução. A primeira imagem demorou 780 ms a mais e o avanço conjunto, 95 ms a mais. Há uma observação por versão e os tempos de rede foram diferentes. Não é possível prometer uma melhoria de latência ou generalizar essa diferença. O deslocamento visual usa marcadores amostrados do vídeo. Um pequeno deslocamento positivo não equivale automaticamente à perda de um lance.

No controle `ba-clock`, com horário divergente, nenhuma das versões confirmou. O recuo visual foi de 5,714 s na C42 e 5,297 s na C43. É um exemplo de recuo de magnitude parecida com o incidente antigo, em uma condição diferente. A inexistência de confirmação mantém o risco em uma troca direta. Consulte a [auditoria](C43/validacao/retorno1.csv). A coluna `action` é o evento de reposicionamento do aplicativo e `choice` é a decisão. É esperado encontrar apenas a decisão quando o próprio período já confirmou antes de READY.

### Retornos diretos sem prova

| Ensaio longo, uma observação por caso e versão | C42 | C43 |
|---|---:|---:|
| Ida próxima à borda | −41,79 s | −42,04 s |
| Volta direta B → A | +35,70 s | +36,37 s |
| Retorno na sequência A → B → A | +48,26 s | +45,59 s |

O sinal negativo significa repetição e o positivo, avanço. A C43 não eliminou os saltos nas trocas sem comprovação. A melhoria na disponibilidade da prova depende de observar o conteúdo correspondente. Se os segmentos não forem iguais, se a janela já tiver descartado o ponto ou se faltar reserva para reproduzi-lo, a conduta indicada com a origem saudável é mantê-la. Quando a origem já falhou, a continuidade exata pode ser impossível.

### Medianas com alternância da ordem dos ensaios

Foram avaliadas [98 trocas sintéticas](C43/validacao/cenas.csv) no emulador. A [comparação pareada](C43/validacao/tempos.json) usa 72 delas, com 12 pares por condição. As ordens ACCA e CAAC alternam a versão de controle A, C42, e a candidata C, C43. Os outros ensaios cobrem sequências mais longas, a auditoria de retorno e os controles. Cada tempo é medido do comando ao avanço conjunto do áudio e do vídeo.

| Condição | Mediana C42 | Mediana C43 | Diferença das medianas | Mediana das diferenças por par | C43 mais lenta |
|---|---:|---:|---:|---:|---:|
| Atraso deliberado | 2.576,5 ms | 2.059,5 ms | −517 ms | −45,5 ms | 5/12 |
| Trecho comum | 2.024,5 ms | 1.763 ms | −261,5 ms | −227,5 ms | 5/12 |
| Perto da borda, reserva insuficiente | 1.768 ms | 1.735,5 ms | −32,5 ms | −37,5 ms | 5/12 |

As confirmações em atraso deliberado e trecho comum foram 24 de 24 para cada versão. A mediana de deslocamento visual sem margem foi de −41,56 s na C42 e −41,79 s na C43. A retomada rápida nesse cenário não significa que a cena tenha sido preservada.

O acréscimo histórico de 287 ms não reapareceu como aumento de mediana nesta rodada. Com atraso deliberado, a diferença entre cada par variou de −1.469 a +241 ms. A diferença das medianas separada por ordem foi de −143 ms em ACCA e −208,5 ms em CAAC. A distribuição dos tempos varia entre os aparelhos virtuais. A mediana combinada de −517 ms não representa uma economia garantida para o usuário. Uma mediana por versão e a mediana das diferenças de cada par respondem a perguntas diferentes.

## Distribuição e verificações

[Baixar o APK da C43](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-43/NuvioTV-Plus-TCL-P755-Candidato-43.apk) · [Página da candidata](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-43) · [Código compilado](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/3831161c7576073fc2da7b031e07a04524e1e1ed)

| Identificação | Resultado |
|---|---|
| Versão | `1.2.0-beta.4-tcl-c43`, código `1128` |
| Pacote | `com.nuvioplus.tv.tclp755`, API mínima 24 e alvo 36, ARM `armeabi-v7a` |
| Tamanho do arquivo assinado | 72.798.705 bytes |
| Certificado SHA-256, igual ao da C42 | `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d` |
| SHA-256 do APK público | `c8d910cccdc14f1c3248823174d1069b757773742f8deca1813758ccb0a5e074` |

O [build](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52195538676) foi vinculado ao commit da candidata e à [assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52201108620). O fluxo de assinatura `tcl-signing-v3` foi mantido. A [publicação pelo Actions](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52201314037) anexou ao rascunho o arquivo assinado. O download do rascunho foi conferido antes de tornar a pré-release pública. O download pelo link público foi comparado byte a byte ao APK assinado.

As assinaturas v2 e v3, o alinhamento do ZIP, a configuração do IntroDB, a revisão embarcada e a igualdade de 1.100 entradas de conteúdo entre APK original e assinado foram verificados. As 28 bibliotecas nativas têm os mesmos hashes da C42. Ver [recibo](C43/validacao/recibo.json), [registro de publicação](C43/validacao/publicacao.json), [cobertura](C43/validacao/cobertura.json) e [instruções de reprodução](C43/validacao/README.md).

## Personalização e teste na TCL P755

A atualização mantém a configuração existente. Os valores relatados para a TV são mínimo de 15 s, máximo de 45 s, início de 5 s, retomada de 3 s, histórico de 0 s, memória nativa ligada, gerenciamento de memória ativo com alvo indicado de 200 MB, ampliação manual desativada, cache de VOD em disco e rede paralela desativados, DNS Cloudflare. Esses são valores de referência do perfil. O instalador não deve forçar novos valores sobre as preferências.

1. Instale sobre a C42. Preserve os dados do aplicativo. Guarde os registros anteriores e limpe somente os diagnósticos antes do teste.
2. Em ESPN e SporTV pelo BestCine, mantenha a fonte 01 por alguns minutos. Verifique primeiro a ida 01 → 03 e a volta 03 → 01 com **Verificar antes de trocar**. Repita começando pela 03. Anote se a troca foi recusada com a origem ainda tocando.
3. Em sessão separada, experimente a troca direta, de preferência fora de um lance importante. Registre o relógio do jogo antes, na primeira imagem e após a estabilização. Compare com o tempo decorrido. Observe o áudio e procure **Pular trecho repetido** no painel de fontes durante o primeiro minuto. Se não aparecer, guarde o diagnóstico mesmo assim.
4. Diferencie a troca solicitada de uma recuperação espontânea. Guarde a versão, a direção, o identificador da sessão, o momento do comando, a margem, os campos de captura, `reverse`, `open`, `natural` e os eventos de repetição. Não compartilhe credenciais, endereços de mídia ou tokens.
5. Confira uma sessão longa sem alternância e o próximo episódio de uma série. Informe qualquer saída inesperada, atraso perceptível, tela preta ou perda de sincronismo. A aprovação no emulador x86_64 não comprova o comportamento do decodificador ARM da P755.

## Procedimento para as próximas candidatas

Manter a branch dedicada, confirmar a última tag publicada e o certificado, consultar o relatório anterior, medir a mesma referência em ambos os sentidos e publicar os limites junto dos resultados. Verificar a assinatura pelo fluxo protegido, a atualização e o conteúdo após o download público. Entregar o link direto do APK, o SHA-256, o relatório técnico e o roteiro de validação física. Evitar declarar resolvida uma condição que só tenha sido bloqueada ou simulada.
