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
