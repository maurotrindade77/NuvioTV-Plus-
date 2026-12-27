# C40 · Continuidade de cena na TCL P755

O objetivo é reduzir o risco de exibir uma cena errada ao trocar manualmente de fonte ao vivo. Quando não se consegue comprovar uma posição segura, a C40 preserva a decisão da C39, avisa sobre a incerteza e deixa a escolha com o usuário. O retorno continua disponível por confirmação explícita.

A branch `nuviotv-tv-p755` estava em `08cf28208fe08a0d7d848c5e095e69513f10364a` no início. A comparação usa como controle instalável a [C39 publicada](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-39), código 1124. A [revisão da C40](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/c5101ec5405fea6d6cb7f1e4f5c04f574ca1e66f) gera a versão `1.2.0-beta.4-tcl-c40`, código 1125. As duas rodadas usaram essa revisão exata.

## Implementação das sete recomendações

| Área | Decisão | Limite |
| --- | --- | --- |
| Relógio MPEG-TS | `TsVideoClock` identifica o PID de vídeo AVC/HEVC via PAT e PMT, valida a estrutura e lê o PTS de 33 bits. O cálculo admite a volta do relógio. | A leitura usa até oito pacotes TS de 188 bytes. A localização temporal aponta um candidato. Para confirmar, o grupo de 2 a 8 partes precisa ter duração, ordem, tamanho e SHA-256 do bloco original. |
| Ambiguidade | `HlsSceneAudit` considera também grupos sobrepostos e alternativas ainda não lidas. Usa impressões CRC dos pacotes exclusivamente para excluir possibilidades. | Se duas leituras adicionais de prefixo não bastarem para eliminar a dúvida, recusa a equivalência. Conteúdo reencodado pode acabar sem confirmação. |
| Antes da troca | O diálogo mantém o foco em permanecer na fonte atual. `LiveSceneReview` observa o destino enquanto a origem toca e tem ao menos 2,5 s de reserva. O usuário pode cancelar ou confirmar sem aguardar a análise. | A prévia exige HLS direto HTTPS da mesma origem, sem credenciais, parâmetros de consulta ou cabeçalhos particulares. Revalida tentativa, comando, origem, perfil, faixa, disponibilidade e publicação. Apenas segmentos declarados imutáveis podem orientar o carregador, que ainda precisa confirmar os bytes a tempo. |
| Quadro provisório | `LiveFrameGate` mantém a cobertura de carregamento existente no fluxo manual compatível. Depois de um reposicionamento, aguarda novo quadro e reprodução ativa. | A proteção termina com cancelamento ou pelo limite de 2,2 s após o primeiro quadro provisório. Depende da cobertura disponível e não força esse caminho com túnel ativo. Não altera o relógio de áudio. |
| Variantes | Vincula a observação passiva à URI efetivamente aplicada se ela identifica uma única variante. Invalida a memória após mudança de variante ou descontinuidade. | A identificação num mestre adaptativo não libera por si só reposicionamento ou reparo. Áudio externo, variantes desconhecidas, DRM, lacunas, partes ou intervalos de bytes impedem a nova prova. |
| Retomada e visibilidade | O diagnóstico distingue prontidão, alinhamento, reprodução, saída e liberação da cobertura. A instrumentação lê marcadores numéricos na tela composta do emulador e observa os callbacks e o avanço conjunto. | A captura é exclusiva da mídia sintética de teste. Não guarda imagens. Pode perder quadros entre leituras. Um callback do renderizador não comprova visibilidade ou sincronismo físico. |
| Custo | Até 1,6 s desde a criação da prévia, 2 MiB de corpos entregues ao leitor e 12 chamadas em série por diálogo. Uma playlist admite até 64 KiB. Um prefixo exige 206 e intervalo exato de 1.504 bytes. | Uma chamada cancelada pode terminar ligeiramente depois do prazo. Os contadores excluem pacotes TCP, TLS e dados lidos internamente pela pilha de rede. A análise não abre um segundo decodificador. |

Foram mantidas a prioridade de recuperação da mesma fonte, a alternativa automática apenas após falha da recuperação, a seleção manual, o filtro de requisições, o isolamento por perfil, as preferências de buffer, memória nativa, DNS e rede. O projeto não redefine esses valores na instalação. O fluxo de episódios e VOD não solicita a prévia de cena ao vivo.

## Evidência local

O kit técnico foi conferido e o ensaio de referência foi reproduzido. O leitor da C40 acertou os 120 PTS de referência. Nos [260 casos](C40/validacao/ensaio.csv) com os segmentos sintéticos, houve 20 posições corretas nas 20 correspondências completas. As 20 duplicatas foram classificadas como ambíguas e nenhum dos outros 220 casos produziu uma posição. Essas linhas são variações de 20 retornos, não representam 260 emissoras independentes.

Na [execução HTTPS local](C40/validacao/https.csv), o caso completo exigiu oito chamadas e 1.261.410 bytes de corpo, incluindo 494 bytes da playlist. Uma tentativa com conexão nova levou 1.491 ms e as quatro com reutilização levaram de 354 a 538 ms. Uma repetição completa também passou. A alternativa duplicada exigiu nove chamadas e foi recusada. A versão mutável ficou restrita ao diagnóstico. Houve uma só chamada nos casos de redirecionamento, resposta 401, 503 com Retry-After de zero e proibição de armazenamento. A resposta integral no lugar de um prefixo e o cancelamento consumiram apenas a playlist no leitor. A resposta lenta expirou. Sem consulta, o custo adicional é zero.

No preparo do ensaio, o servidor local ainda não havia sido iniciado e os pedidos expiraram. Corrigi o lançador. Sob carga simultânea de compilação, uma conexão fria também expirou após 494 bytes, com dois pedidos iniciados e um recebido pelo servidor. Separei as contagens do cliente e do servidor e mantive o prazo. Esse resultado ilustra a perda de oportunidades no caminho crítico. Os testes de Android usam o servidor sintético HTTP e os comandos do laboratório. Eles exercitam a reprodução real do emulador, mas não representam prévias HTTPS concluídas pelo diálogo na TCL.

## Compilação e ocorrências

- No primeiro ciclo local, o compilador havia começado antes do fim da edição. A classe gerada ainda não limpava o estado ao mudar a variante. A recompilação da revisão final gerou o FullDebug e o APK de instrumentação e passou em 4.239 testes, com uma omissão esperada.
- Na primeira tentativa do [build no Actions](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52048737167/attempts/1), a suíte registrou `UncaughtExceptionsBeforeTest` antes de um teste de `StreamLinkCacheDataStoreTest`. O registro não permite atribuir a origem da exceção ao cache. A [segunda tentativa](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52048737167/attempts/2) na mesma revisão passou em 4.239 testes Debug e 862 Release. O único ignorado em Debug precisa de uma URL externa real. Todos os 4.231 e 854 testes aprovados na C39 foram localizados por nome e passaram novamente. Os oito novos passaram nas duas variantes.
- No [primeiro lote Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52048752325), o teste `gridAndHistoryLeaveAnActiveTransmissionAlone` não encontrou a visita persistida em 12 s. A repetição apenas do trabalho com falha e o [segundo lote](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52056010042) passaram em 97 testes de interface cada, sem alterar o limite. A causa do primeiro atraso permanece em observação.
- Foram verificadas 12 migrações com reinício em Android API 36 x86_64, cobrindo as três políticas HTTP e os dois estados de DNS em cada rodada. A instrumentação confirmou preferências, perfis, dados de reprodução, histórico, controles e permissões. Não houve ANR nem falha nativa registrados nesses reinícios. Em ASK com DNS desativado no segundo lote, o Android prorrogou a inicialização em 8.017 ms. O intervalo entre vinculação e entrada no aplicativo chegou a 10.739 ms. O registro de prorrogação foi preservado no resumo. Não houve outro incidente nesses registros. O laboratório conferiu ainda oito configurações de cabeçalho e as três escalas do temporizador em cada rodada.

## O que mudou na prática

Os dois lotes contêm 196 trocas sintéticas, 98 da C39 e 98 da C40. Em cada versão houve 50 confirmações por conteúdo, oito aproveitamentos do par anterior e 40 trocas sem evento de alinhamento. Dentro desse total há 72 pares de comparação direta. Estão incluídas as recusas de equivalência. Os comandos de laboratório executam a troca sem perguntar ao usuário.

| Medida por cenário | C39 | C40 |
| --- | ---: | ---: |
| Confirmações com fonte atrasada | 24/24 | 24/24 |
| Confirmações com trecho compartilhado | 24/24 | 24/24 |
| Confirmações na ida com reserva curta | 0/24 | 0/24 |
| Retornos com grupo comprovado | 2/2 | 2/2 |
| Retornos aceitos só por relógio | 0/2 | 0/2 |
| Deslocamento mediano na ida com reserva curta | −41,94 s | −41,89 s |
| Primeira amostra conjunta mais de 1 s à frente, fonte atrasada | 2/24 | 4/24 |
| Primeira amostra conjunta mais de 1 s à frente, trecho compartilhado | 0/24 | 0/24 |

**Ida.** Na C40, a posição desejada deixaria entre 2,420 e 3,288 s na janela publicada. A regra exige 31,5 s para esses segmentos de 15 s. A variante identificada não cria a reserva ausente. As 24 trocas para esse destino preservaram a posição segura. O recuo de aproximadamente 42 s continua reproduzível.

**Retorno.** Nos dois ensaios com prova, o primeiro marcador depois do avanço conjunto ficou 224 e 409 ms à frente do comando. Nos ensaios apenas com relógio, não houve confirmação e os marcadores ficaram 5,50 e 5,94 s atrás. Nas sequências longas sem prova, os retornos diretos avançaram 35,77 e 39,02 s na C40, contra 36,64 e 36,14 s na C39. Na volta A → B → A avançaram 45,07 e 49,92 s na C40, contra 47,48 e 44,71 s na C39. Não se comprovou ganho nesses retornos. Os 20 acertos do kit são possibilidades com os bytes disponíveis. O leitor continua dependente da janela, do prazo e das leituras reais do destino.

**Escolha e risco.** Na janela real de diálogo do emulador, foram duas escolhas de manter a origem sem selecionar a outra fonte, duas confirmações explícitas com aviso e dois retornos explícitos, somadas as rodadas. Esses testes exercitam os comandos e o foco. Não contabilizam tempo de reprodução. Em separado, os 24 comandos sintéticos com reserva curta forçaram a troca nas duas versões. No teste HTTPS houve um cancelamento explícito por execução, com zero evidências aproveitadas nesse caso. Não há contagem física de cancelamentos por Voltar nem de confirmações com risco em canais reais. Nenhuma das duplicatas ou dos controles negativos do kit autorizou uma posição incorreta.

**Retomada.** A mediana das 72 diferenças entre a C40 e a C39 até o avanço conjunto foi +21 ms. A C40 demorou mais em 38 pares. O p95 foi +834 ms, com extremos de −2.020 a +1.674 ms. As medianas foram +109,5 e −71,5 ms por rodada, +116,5 ms na ordem ACCA e −21,5 ms na CAAC. Por cenário foram +144 ms na fonte atrasada, −114,5 ms no trecho compartilhado e +61,5 ms na reserva curta. A dispersão e a inversão de sinal impedem concluir que a C40 ficou mais rápida.

**Tela composta na fonte atrasada.** O primeiro marcador legível foi encontrado em todas as 24 trocas por versão. Houve 133 leituras legíveis em 177 capturas na C39 e 122 em 166 na C40. A mediana do fim da primeira captura legível passou de 2.217 para 2.506 ms. Uma leitura da C39 terminou antes de observar avanço conjunto e nenhuma da C40. Em ambas, nenhum primeiro marcador legível ficou mais de 1 s atrás do comando. Não há garantia de ausência de quadros intermediários. O callback de primeiro quadro só esteve disponível em 22/24 e 23/24 casos, respectivamente. Houve 23/24 registros de início de reprodução por versão, 24/24 de áudio e 24/24 de avanço conjunto. O marcador medido inclui o tempo em que a mídia já andou entre o comando e a leitura.

**Ponto de atenção.** O maior contador de descarte entre os pares atingiu 36 na C40, contra nove na C39. O caso ocorreu na primeira repetição CAAC da segunda rodada, com fonte atrasada. A primeira captura consumiu 2.262 ms sem marcador legível. O callback de vídeo chegou em 1.207 ms, o de reprodução em 1.386 ms, o relógio de áudio em 1.717 ms e a amostra conjunta em 3.399 ms. O teste aguarda a captura antes de amostrar outra vez. O dado não distingue custo da instrumentação de uma perda perceptível na TV. Entre as 24.430 amostras de qualidade consolidadas das duas versões, uma amostra da C39 não informou formato. Nenhuma informou velocidade incorreta ou resolução inferior. Descartes e exposição devem ser acompanhados na P755.

## Verificação na TV

1. Instale a C40 sobre a C39. Preserve os dados. Confira o perfil, os favoritos e a sincronização. Se ainda usar o ajuste informado anteriormente, confira 15/45 s de buffer mínimo e máximo, 5 s iniciais, 3 s após travamento, histórico de 0 s, gerenciamento automático, memória nativa e DNS Cloudflare.
2. Preserve os diagnósticos anteriores que quiser comparar e limpe apenas a área de diagnósticos. Em ESPN e SporTV, anote a hora e uma fala ou o relógio do jogo. Com as fontes 01 e 03 disponíveis, teste Voltar e depois Manter fonte atual. Confirme que a origem continua tocando.
3. Confirme 01 → 03 → 01, depois 03 → 01 → 03. Repita com retorno rápido, após alguns minutos e com atraso intencional. Experimente também o retorno pelo painel de fontes. Anote separadamente segundos de espera, de programa repetido e de programa perdido, além de quadro antigo, tela preta, áudio antecipado e foco do controle.
4. Repita após uma transmissão prolongada e confira retomada de filme, legenda e próximo episódio. Caso haja encerramento, guarde os eventos da sessão e indique se houve mensagem do Android, retorno ao menu ou reinício. Omita URLs, identificadores de conta e tokens.

[Como reproduzir os ensaios](C40/validacao/README.md) · [Contagens](C40/validacao/resumo.json) · [Medições](C40/validacao/amostras.json) · [Cobertura JVM](C40/validacao/cobertura.json) · [Migrações e interface](C40/validacao/results.json)

## Distribuição verificada

[APK da C40](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-40/NuvioTV-Plus-TCL-P755-Candidato-40.apk) · [Pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-40) · [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52059871877) · [Envio pelo Actions](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52059993012)

O APK público pesa 72.778.225 bytes. A versão contém somente a ABI `armeabi-v7a` e preserva o pacote `com.nuvioplus.tv.tclp755`, os 28 binários nativos e o certificado da C39. A validação do FullRelease incluiu as verificações do workflow sobre o APK minificado, inclusive TMDB, além da identidade, permissões, IntroDB e revisão. O comparador confirmou as 1.100 entradas originais. O download público sem credenciais coincidiu byte a byte com o artefato da assinatura protegida. O verificador Android confirmou v2 e v3 e o alinhamento passou com páginas de 16 KiB.

| Registro | SHA-256 |
| --- | --- |
| APK antes de assinar | `6f8d2c2c15b5ddf165b79ab9ee685a553d57e75756edab083426f906ba74e715` |
| APK publicado | `73da6d2966a46f862dd0085da0b482edeec3ae0874d9a30eb36bed27c7ae657f` |
| Certificado | `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d` |

[Recibo](C40/validacao/recibo.json) · [Publicação](C40/validacao/publicacao.json) · [Identificadores dos artefatos](C40/validacao/artefatos.json)
