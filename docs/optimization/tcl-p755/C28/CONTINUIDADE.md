# C28 em desenvolvimento • TCL P755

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
