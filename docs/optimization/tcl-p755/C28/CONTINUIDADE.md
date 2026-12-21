# C28 • Histórico de desenvolvimento na TCL P755

**Atualização de 21/12/2026.** A [pré-release ARM32](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-28) foi publicada após esta etapa. Consulte o [relatório de distribuição](../RELATORIO-TCL-P755-C28.md) para as verificações de assinatura, atualização, testes e pendências físicas. O restante deste arquivo e o recibo em `log/` descrevem o estado anterior à assinatura.

Base de produção `b0943a8ed` (C27), estudo concluído em `210edce6b`. A ponta da branch continha o estudo e o mesmo app da C27. Matrizes e gravações históricas não foram substituídas. O caderno privado e os identificadores de sessões físicas ficam fora do repositório.

## Separação dos casos

- Na TV, dois intervalos de espera de 1.476 e 3.756 ms com reservas de 161 e 93 ms, na mesma tentativa. No primeiro, posição e reserva somavam o comprimento da janela HLS. No segundo havia transferência em andamento. Não há 404 ou troca de fonte nos eventos visíveis. Os 5.251 ms do painel de tentativas são outra medição dos mesmos intervalos. A causa continua aberta.
- O episódio da C26 teve relato de reprodução completa e uma medição de consumo. A tentativa detalhada não estava mais presente. Não associar um agregado de add-on a um título por aproximação.
- No laboratório, publicação tardia após indicação explícita do servidor, bloco permanentemente ausente, variante desalinhada e troca sem correspondência são situações independentes. Um 200, ausência de erro 2004 ou sequência crescente não comprovam a apresentação da cena.
- Preservar posição deliberada, qualidade e política de rede. Sem salto fixo, busca paralela ou sondagem. A hipótese de publicação tardia precisa de contraprovas antes de habilitação na distribuição. O controle de 42 s continua válido onde falta uma referência temporal comum.

## Verificações iniciais

- Reexecutados os verificadores C28/lab/verificar.py e C27/validacao/lab/checar.py sobre as tabelas históricas. Foram conferidos 46 ensaios e 32 pares anteriores. Não são execuções físicas novas.
- Na lógica do gravador da C27, uma marca aos 30.500 ms sem evento intermediário após o prazo ficou fora do registro. Com evento aos 30.001 ms, foi salva no segundo registro. Cobrir ambos os lados e a fronteira inclusiva.

## Implementação iniciada

- `3c5c46e85` corrige o limite do gravador. O teste novo falhou no código anterior aos 30.001 ms e passou com a correção. Primeira rodada FullDebug dirigida com 157 testes em 20 classes, sem falhas ou omissões. Rodadas posteriores devem incluir os testes adicionais.
- Histórico técnico por visita, separado do consumo e do painel de incidentes. Captura passiva pelos callbacks do player, pelas respostas HTTP observadas e pela amostragem já existente. Escrita por perfil em fila limitada, com coalescência, confirmação do DataStore para a marca manual e invalidação de gravações antigas. Controles de coleta anteriores continuam valendo. Até cinco registros por perfil em sete dias, teto de 256 KiB, oito tentativas detalhadas, 96 eventos e 128 amostras por sessão. O orçamento pode reduzir o histórico. Sessões interrompidas aparecem parciais. Uma atualização compatível preserva os dados locais, sem reconstruir registros que a versão anterior não armazenou.
- Em Ajustes → Reprodução → Log avançado de reprodução, fotografar o resumo ou percorrer as páginas. O cabeçalho identifica versão, sessão e hora. Nomes começam ocultos e são resolvidos apenas por correspondência da visita com o consumo local. Limpeza do log separada. Na reprodução, usar Marcar problema e conferir a confirmação. Quando viável, aguardar mais 30 segundos para captar a retomada.
- Observar a reserva, a janela e as cargas pendentes ao entrar em espera. Conservam-se amostras disponíveis dos 30 segundos anteriores e posteriores, com prioridade para as mais recentes e indicação de cortes. A saída indicada pelos contadores não comprova áudio audível ou quadro visível. Delta local de troca não mede repetição de cena. CPU é tempo acumulado do processo desde a captura, não percentual. Não somar heap, memória nativa e memória livre.
- `python3 -B docs/optimization/tcl-p755/C28/lab/continuidade.py` confere seis controles históricos. Com um diretório de dados e um CSV prévio de ensaios obrigatórios (ensaio,caso,rodada), rejeita ausência de ensaio, pedido sem evidência visual, reinício ou recuo nas amostras. Contraprovas executadas com I/hole-flag e Y/hole-next 2 rejeitados, O/hole-flag e Y/hole-next 1 aceitos pelo critério amostral. Não comprova todos os quadros ou o sincronismo.
- A política de GET, a correspondência entre fontes, os buffers e a saída audiovisual seguem a C27. Manter o experimento Y isolado enquanto houver divergência visual. A distribuição exige comparar as mesmas cenas e os marcadores de áudio, incluindo o segundo posterior à transição, medir o custo do log e testar na TV.

## Contraprova de publicação tardia em servidor controlado

A bateria nova em `log/` contém 114 execuções de 32 cenários distintos. O controle usou a classe de produção da C28, idêntica à C27. O protocolo de laboratório compila cópias temporárias do carregador. Nenhum dos patches em `lab/` está aplicado no aplicativo.

| Execução | Casos | GET recebidos | Resultado |
|---|---:|---:|---|
| c27 | 25 | 79 | Reproduz as decisões do controle anterior |
| restrita | 25 | 84 | Reproduz as decisões de Y, incluindo o quarto GET após o sinal |
| z1-restrita | 32 | 106 | Com dois avisos sem avanço, Y abandona o bloco no primeiro aviso |
| z1-vigente | 32 | 107 | Aguarda a publicação válida dentro do prazo e recupera o corpo no quarto GET |

No caso `duplicada`, o servidor notificou a mesma janela duas vezes antes de avançar aos 450 ms. O protótipo novo recebeu o corpo esperado no quarto pedido iniciado 455 ms depois do terceiro, com 12.040 ms de reserva simulada ao final. Reinstala-se o observador antes de conferir a janela. Acordar sem avanço não autoriza o GET nem estende o prazo. O cancelamento, a validade encerrada, a fonte liberada, a janela regressiva e um sinal fora do prazo encerraram com três GET. A resposta 503 preservou a instrução de 20 s e a 429 preservou 30 s. A ausência persistente continua sem solução por esta via.

A mídia sintética local de 240 s foi regenerada em 1080p, H.264 e AAC. O bloco 70–74 tem 1.253.020 bytes e SHA-256 `b0793ef6b8a413bec2f36664cd02eb7252841788b65e9ffade75d329b5206748`. Difere byte a byte da codificação histórica. A comparação de integridade usa a referência local idêntica para cada par. O caso `midia_incorreta` retornou 200 com o tamanho esperado e falhou na comparação de bytes. O digest está disponível apenas ao ensaio. Nem os tempos locais nem a reserva simulada constituem medição na TCL.

Para repetir a partir da raiz, use diretórios temporários novos em um host com as dependências do projeto, Kotlin, FFmpeg e o SDK Android disponíveis.

```bash
lab=docs/optimization/tcl-p755/C28/lab
work=$(mktemp -d)
bash scripts/c17/timeline.sh "$work/media" 240
bash "$lab/gradle.sh" "$work"
MODES="c27 restrita" bash "$lab/http.sh" "$work" "$work/media"
bash "$lab/sinais.sh" "$work/extra" "$work/testcp" "$work/media"
python3 -B "$lab/continuidade.py"
```

O controle visual conservador e a comparação do corpo são independentes. O evento de Y2 com 5765 → 5756 em torno da saída do bloco continua inconclusivo. A troca sem tempo comum permanece com desvio desconhecido, sem avanço artificial de 42 s. Não há mudança de protocolo, ampliação do orçamento do player, envio de diagnósticos ou coleta de imagens no app. As capturas da interface pertencem exclusivamente ao teste Android com dados sintéticos.

## Evidências de desenvolvimento

Produção e testes JVM em `4da6fa9df`. Os commits seguintes até `622b9219d` alteram a instrumentação, as verificações e o laboratório. A tag da C27 continua em `b0943a8edb836b53f328e9374063fb41e36d2734`.

| Ambiente | Verificação | Resultado |
|---|---|---|
| Cloud, SDK 36, Java 17 | `:app:testFullDebugUnitTest` | 4.106 aprovados em 561 classes, zero falhas. Um teste de AFR ignorado na origem exige credenciais de debrid |
| Cloud | `:app:testFullReleaseUnitTest` com a seleção do workflow | 580 aprovados em 94 classes, zero falhas ou omissões |
| Cloud | Auditoria dos XML pelo código do workflow e compilação da instrumentação FullDebug | Sete testes C28 executados em cada variante. Compilação concluída |
| [Actions 50862683705](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50862683705) | Android TV API 36, FullDebug 1113 em `8520491a8`, laboratório `log` | Quatro execuções em 1080p e uma em 720p. Todas aprovadas |
| [Actions 50861966170](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50861966170) | Primeira preparação do laboratório | Cancelada antes dos testes para corrigir a referência de versão do laboratório em `a5afc15e8` |

No ensaio com servidor controlado e atraso HLS, `C28PlaybackLogTest` detectou uma espera de 928 ms e nove amostras. Conferiu sessão e tentativa, reserva, janela e transferências após sair do player. Manteve a instância e a fonte, sem nova consulta ao add-on. Os 928 ms são uma observação do emulador. Não descrevem o incidente da TV. O teste de armazenamento verificou marca persistida, sessão parcial e encerrada, rejeição de gravação antiga, perfil distinto, coleta desligada e limpeza independente.

### Leitura por câmera

Imagens reais da interface com registros fictícios de teste. Não há gravações do proprietário. O ensaio acionou Seguinte pelo direcional e botão central, retornou da ajuda, alternou os nomes e a sessão e confirmou ou cancelou a limpeza. O tempo de 5,232 s foi fornecido à tela sintética para testar a apresentação do resumo. A amostra fictícia sem tentativas detalhadas deve indicar indisponibilidade.

| Tela | 1920 × 1080 | 1280 × 720 |
|---|---|---|
| Resumo | [Ver captura](log/c28-1080-summary.png) | [Ver captura](log/c28-720-summary.png) |
| Marca manual | [Ver captura](log/c28-1080-marks.png) | [Ver captura](log/c28-720-marks.png) |

### Pendências antes de uma distribuição

1. Comparar custo de CPU, memória, escritas, inicialização e descartes com coleta ligada e desligada. Validar atualização por cima, classes de falha e restauração após interrupção.
2. Medir os tempos de apresentação e os marcadores de áudio em paralelo às amostras visuais. Verificar o caso Y2, a disponibilidade real do mesmo trecho e a margem necessária para troca de fonte sem perda.
3. Medir na P755 com a mesma saída de vídeo e áudio, sem inferir resultados de HDR, sincronismo ou estabilidade prolongada a partir do Android TV emulado. Na próxima sessão real, registrar o momento da pausa, marcar o incidente, aguardar a recuperação e fotografar o resumo e as páginas de incidentes, rede e contexto com nomes ocultos.
4. O trabalho atual inicia a C28. Não foram acionadas a assinatura e a distribuição. Não há APK C28 para instalação.

## Fechamento desta etapa de desenvolvimento

A [regressão geral 50873991429](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50873991429) passou na revisão `263e62cfc8ea06ea8ef27a6d4cf76128fd780cc3`. Conferidos seis XML baixados, com 84 execuções aprovadas, sem falhas ou omissões. A suíte principal teve 76 e os ensaios complementares de painéis e coleta somaram oito. Essa contagem inclui repetições em configurações de tela diferentes. Os testes de JVM e o código de produção permaneceram idênticos aos de `4da6fa9df`. [Recibo da etapa](log/validacao.json).

### O que mudou nos testes

- Na [primeira regressão](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50862112189), 82 de 83 execuções passaram. O teste da C24 só observava a saída após uma reabertura. Com uma injeção e zero reaberturas descartou todos os dados de progresso. A revisão `b687c7418` exige um único GET de recuperação do mesmo segmento, a carga completa registrada pelo Media3, progresso conjunto e sustentado, mesma instância, zero reaberturas e zero consultas de fonte. A verificação anterior não conseguia distinguir recuperação local de ausência de progresso.
- Na [segunda regressão](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50868240771), 83 de 84 passaram. O segmento 6 foi carregado integralmente. O teste adicional de persistência HLS não observou o intervalo de espera exigido com o atraso fixo de 6 s. A janela tinha 8 s e o player estava pronto ao fim do prazo. Essa execução não identifica se houve esgotamento da reserva. O servidor do ensaio passou a segurar a resposta até observar BUFFERING e mais 350 ms. O limite de resposta é de 12 s, o prazo original de 33 s inclui a espera e a retomada. Não se alterou a reprodução.
- Na rodada final, o servidor reteve a resposta por 6.547 ms no teste do log. A espera registrada no player foi 426 ms com nove amostras. No teste distinto de 404 transitório houve uma resposta 404 e uma entrega de 38.540 bytes, igual ao tamanho esperado. A carga terminou em 763 ms, os contadores de áudio e vídeo avançaram conjuntamente aos 858 ms e a observação sustentada chegou a 15.058 ms. Houve zero reaberturas e zero consultas de fonte. O teste comprova a carga e o progresso dos contadores. Não identifica cada quadro ou o som audível.
- Os 114 ensaios HTTP locais abrangem 32 cenários distintos. O novo mecanismo de espera por publicação permanece em cópia de laboratório. O retorno tardio, a falta permanente de um bloco e a repetição entre fontes sem relógio comum ainda exigem decisões de reprodução separadas. O aplicativo não tenta adivinhar o deslocamento.
