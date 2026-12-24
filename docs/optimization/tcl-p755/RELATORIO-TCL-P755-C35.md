# C35 para a TCL P755

[Prévia publicada](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-35) · [APK assinado](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-35/NuvioTV-Plus-TCL-P755-Candidato-35.apk) · [Revisão compilada](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/cae0959447d326d932924b979f5d958460738c4e) · [Compilação](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51644574159) · [Laboratório](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51644597094) · [Assinatura](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51654176838) · [Anexo do APK](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51654337709)

A versão `1.2.0-beta.4-tcl-c35`, código 1120, usa a branch `nuviotv-tv-p755` e a revisão `cae0959447d326d932924b979f5d958460738c4e`. A referência de comparação é a [C34](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-34), código 1119. A base da branch já incluía o relatório da C34. A tag da C35 aponta para a revisão compilada, e a documentação de resultados foi acrescentada depois.

A C35 prioriza a fonte em uso. Quando uma playlist HLS retorna 404 com mídia ainda disponível, o aplicativo pode adiantar a consulta ao add-on. A aplicação da resposta depende de uma falha efetiva do player. Se o vídeo continuar até a saída ou a playlist voltar a avançar, a C35 não deve causar um reinício para usar a resposta.

## Evidência da C34

Na sessão da ESPN de 24/12, o primeiro 404 da playlist apareceu aos 114.614 ms com 38.207 ms de reserva. O erro do player veio aos 152.788 ms, com reserva zero. A C34 programou a espera de 2.000 ms, registrou a renovação aos 155.016 ms e voltou a reproduzir aos 157.532 ms. O intervalo entre erro e PLAY foi de 4.744 ms. O usuário viu a fonte 01 antes e depois. A troca para 03 foi observada em outro aplicativo. O índice exibido por si só não demonstra se o endereço mudou.

O segundo 404 tinha 51.804 ms de reserva. A última amostra ainda indicava reprodução cerca de 19,5 s depois. A C35 adia a consulta para evitar uma requisição nesse caso. O SporTV sem 404 e os testes anteriores de série servem como referência de funcionamento. Nenhuma gravação pessoal, URL real de mídia, credencial ou identificador de sessão foi incluído no relatório.

## Decisão de recuperação

1. O observador aceita uma falha final de carga 404 para a playlist da transmissão HLS ao vivo já iniciada. Com pelo menos 5 s em reserva, aguarda o maior entre 2 s e a reserva menos 9 s. Antes de consultar, verifica novamente a reprodução, a rede ativa, o perfil, o player, a política HTTP e a presença de pelo menos 1 s em reserva.
2. A consulta usa a instalação e o item atuais. Compartilha o limite de uma consulta por 60 s e a espera indicada pelo servidor. Não abre outro player. Uma alteração da playlist, comando de reprodução ou fim de sessão invalida a preparação pendente. O modo de atraso manual impede antecipação.
3. Se o mesmo erro chegar ao player, uma resposta fresca pode ser usada por até 15 s. Com candidata equivalente pronta e endereço diferente, a espera inicial de 2 s já transcorreu durante a reserva. A espera do servidor continua obrigatória. Se a consulta já estiver em andamento, a recuperação aguarda sua conclusão dentro do prazo original de 12 s.
4. Sem equivalente utilizável, a primeira tentativa reabre o item original. Só uma nova rejeição 404 de entrada ou manifesto, no mesmo incidente e antes da confirmação de estabilidade, permite usar uma alternativa. A alternativa deve ter endereço HTTPS direto, identificação distinta e pertencer à resposta de rede da mesma instalação para o mesmo item. É retida por até 30 s, com verificação de rede e histórico de URLs. Há no máximo uma troca automática desse tipo por incidente. Não se fixa o número 03.
5. A regra de progresso estável já existente encerra o incidente. O evento STABLE_PROGRESS preserva a fase atual no resumo. Um segundo erro depois da confirmação abre um novo incidente.

Os limites de 9 s, 15 s e 30 s são escolhas de engenharia para esta candidata. A reprodução ainda pode interromper na falha fatal. A C35 não faz a substituição de playlist dentro do decodificador em execução. A janela de antecipação reduz trabalho pendente, sem garantir a duração da retomada. Os 404 de segmento seguem os critérios da C34. A nova alternativa não se aplica a VOD, à reprodução com atraso manual ou a uma simples variação de janela.

## Diagnóstico no televisor

| Registro | Interpretação |
|---|---|
| LOAD ou PLAYER com phase=OPENING ou PLAYBACK | Falha antes ou depois do primeiro PLAY daquela tentativa. A causa classificada usa código e tipos de exceção. |
| MEDIA HLS LOOKUP, READY ou USED | Consulta iniciada, resposta fresca recebida ou resposta reaproveitada. READY sozinho não prova retomada. |
| AUTO REOPEN | Nova preparação do item atual. |
| AUTO RENEWED | Endereço renovado para uma fonte equivalente. |
| AUTO FALLBACK | Seleção de uma alternativa após falha da tentativa anterior. |
| PLAY e AUTO STABLE_PROGRESS | Retorno da reprodução e confirmação posterior de progresso. |
| bufferMs | Reserva informada pelo player naquele momento. Um valor ausente permanece desconhecido. |
| HLS WINDOW OUTPUT | Mudança de sequência e recuo de posição acompanhados por avanço de uma saída. O aviso é limitado a um por minuto. |

Em HLS ao vivo, o avanço de um contador de saída evita CLOCK_5 e CLOCK_12 indevidos quando a posição relativa fica presa no zero. A divergência de uma única trilha continua sendo observada. Uma atualização de playlist sozinha não comprova movimento do vídeo ou do áudio. Permanecem os limites de 40 eventos por tentativa, 96 fatos e 128 amostras no contexto do log. Erros, decisões, marcas e amostras próximas recebem preferência. Ainda pode haver descarte em incidentes densos.

A simulação com as 27 amostras da TCL de 23/12 reproduziu dois CLOCK_5 sem a correção e nenhum com a regra de HLS. O controle com os dois contadores parados manteve CLOCK_5 e CLOCK_12. Na reconstituição da segunda tentativa da ESPN, o tempo de reprodução foi de 522.154 ms e a transição indevida de 517.166 ms foi eliminada.

## O que preservar na TCL

Para comparar com a C34, mantenha os valores utilizados na TV. O buffer mínimo era de 15 s, o máximo de 45 s, o inicial de 5 s, a retomada de 3 s e o histórico de 0 s. A gestão automática indicava 200 MB com memória nativa ativa. O cache VOD em disco e a rede paralela estavam desligados. A C35 não impõe esses valores a outros perfis. O código de configuração, DNS Cloudflare, controles de requisições de add-ons, proteção HTTP e recuperação de segmentos foi preservado.

## Verificação física pendente

Na TCL, conferir primeiro o canal com a mesma fonte. Se ocorrer um novo erro, guardar o log avançado, a linha do tempo e o incidente da mesma sessão antes de abrir muitos canais. Registrar o número da fonte antes e depois. Medir o intervalo de PLAYER até PLAY separadamente do tempo entre LOAD e PLAYER, conferir o áudio e a cena e observar se aparece STABLE_PROGRESS. Comparar também o SporTV e um episódio de série com pausa, busca e troca manual. O ensaio automatizado não determina se a saída física da TV ficou sincronizada.

## Ensaios complementares

- A seleção local de 59 testes passou, incluindo os 13 casos da C35. É uma verificação adicional e se sobrepõe à suíte do GitHub.
- O [ensaio de playlist](C35/lab/README.md) usou 42 requisições locais, com redirecionamentos 307 e 302, e verificou 12 situações com o controlador e o relógio simulado. Na reconstituição com 38.207 ms de reserva, a consulta foi programada para 29.207 ms depois do erro de carga. A resposta válida evitou a espera adicional de 2 s e houve somente uma consulta. A medição exclui a nova preparação do decodificador e não prevê o intervalo até a imagem voltar.
- A primeira execução da compilação parou por HTTP 429 do Maven Central. A segunda registrou uma falha isolada no teste C33OriginTest.firstCatalog. Um [experimento de isolamento](C35/lab/README.md#isolamento-dos-servidores-de-teste) reproduziu o 429 com a reutilização da porta de um servidor simulado. A causa específica no runner não pôde ser confirmada.

## O que ocorreu nos ensaios Android TV

Os testes Android usaram um emulador x86_64 API 36, builds FullDebug e mídia sintética em rede local. A TV do usuário executa ARM32 e API 31. Não foram feitas consultas a canais reais ou a servidores de add-ons. Os testes de falhas de **segmento** verificam se o comportamento da C34 foi preservado. A renovação antecipada de **playlist** foi verificada em testes do controlador, incluindo a simulação específica dos redirecionamentos.

### Segmento que permanece indisponível

| Ensaio | C34 | C35 |
|---|---:|---:|
| Falha persistente | 18,890 s | 23,682 s |
| Trecho ausente | 18,672 s | 23,945 s |
| Falha prolongada | 18,650 s | 24,054 s |
| Contraprova da falha prolongada, primeira execução | 24,368 s | 18,846 s |
| Contraprova da falha prolongada, segunda execução | 23,874 s | 18,752 s |
| Trecho restabelecido no quinto pedido | 8,288 s | 8,563 s |

A tabela compara o maior intervalo **concluído** entre amostras com progresso. Nos três primeiros cenários, a C34 aplicou esperas de 2, 5 e 10 s quando a referência inicial passou do trecho 65 para o 70. Na C35 o trecho de referência permaneceu no 75 durante as novas tentativas e as esperas foram de 2, 5 e 15 s. Nas duas contraprovas os papéis se inverteram. Ambas recuperaram o trecho que retornou no quinto pedido. Esses cenários preservam as duas durações possíveis na C34 e na C35. Os registros não demonstram uma penalidade fixa de 5 s por versão nem justificam reduzir incondicionalmente o tempo entre pedidos. Ver [linhas do tempo](C35/validacao/recuperacao.json) e [contraprova](C35/validacao/contraprova.json).

### Limites de observação

O ensaio de janela normal não registrou espera após iniciar em nenhuma das duas versões. Ao atrasar a entrega da playlist, houve uma espera completa de 3.535 ms na C34 e outra ainda em andamento depois de 632 ms na última amostra. Essa última não tem tempo de recuperação conhecido. A C35 registrou uma espera completa de 2.293 ms. Com atraso no corpo da resposta, foram 3.958 ms e 4.201 ms, respectivamente. São injeções controladas, com uma execução por versão. Ver [observações prolongadas](C35/validacao/prolongado.json).

A validação estrita de todas as resoluções não fechou no cenário de trecho ausente da C35. A validação estrita do término de todas as esperas não fechou na janela com atraso da C34. Os arquivos de descrição foram gerados com `--descrever` em `conferir-tv.py` e `prolongado.py`. Este modo registra a resolução desconhecida e a espera incompleta, inclusive quando o limite inferior supera 500 ms. A verificação padrão continua recusando essas lacunas. As amostras incompletas não foram convertidas em sucessos nem em zeros.

### Continuidade e tempo de troca

O laboratório alternou a ordem de instalação das duas versões no mesmo emulador de cada sequência. Os valores medem o intervalo entre o comando de troca e a observação conjunta de saída de áudio e vídeo. A última coluna usa a mediana das diferenças calculadas par a par. Valor positivo indica maior tempo da C35.

| Ensaio | Pares | Mediana C34 | Mediana C35 | Diferença pareada |
|---|---:|---:|---:|---:|
| Atraso manual sem pausa | 12 | 1.944,5 ms | 2.184,5 ms | +141 ms |
| Trecho compartilhado | 12 | 1.728,5 ms | 1.651,5 ms | −35,5 ms |
| Sem referência comum | 12 | 1.551,5 ms | 1.395 ms | −96 ms |
| Todos | 36 | 1.676 ms | 1.658,5 ms | −35,5 ms |

A C35 demorou mais em 17 dos 36 pares. Com atraso manual, a diferença variou de −963 a +1.640 ms e até o sinal da mediana mudou entre as duas ordens de instalação. Não há base para prometer uma melhora geral de velocidade ou atribuir +141 ms fixos à versão. Ver [pares](C35/validacao/pares.json), [tempos](C35/validacao/trocas.csv) e [diferenças](C35/validacao/diferencas.csv).

As duas revisões reconheceram as 12 referências com atraso manual sem pausa e as 12 com trecho compartilhado. Na C35 o primeiro marcador observado com atraso manual ficou entre +7 e +1.844 ms em relação à cena anterior. Em duas observações avançou mais de 1 s. Nenhuma delas recuou 5,7 s. A continuidade depende da correspondência entre as janelas.

- Após pausar, retomar e trocar, persistiu o recuo de 5.878 ms na C34 e 5.998 ms na C35, uma observação em cada versão.
- Apenas com o par de trechos anteriores, o recuo de posição na C35 ficou entre 2.994 e 3.669 ms em quatro observações, incluindo as contraprovas.
- Sem referência comum, a mediana de recuo de posição foi 42,063 s na C34 e 41,911 s na C35. O player conserva o atraso relativo e não consegue identificar a mesma cena.

Os 12 conjuntos regulares, prolongados e pareados somaram 10.880 amostras ativas. As 10.878 com resolução disponível indicaram 1920×1080. As duas sem resolução foram na C35, nos cenários `hole-absent` e `hole-exhausted`. Em duas amostras faltou também o contador de vídeo e em uma o de áudio. A velocidade informada foi 1×. Os contadores não comprovam sincronismo físico. Ver [qualidade](C35/validacao/qualidade.json) e [continuidade](C35/validacao/continuidade.json).

## Validação e distribuição

| Verificação | Resultado |
|---|---|
| FullDebug JVM | 4.203 aprovados. O teste externo de taxa de quadros com URL real de MP4 permaneceu ignorado. |
| Seleção FullRelease JVM | 812 aprovados, sem omissões. |
| Comparação nominal com a C34 | Todos os 4.190 e 799 casos antes aprovados permaneceram aprovados. Cada conjunto acrescentou os mesmos 13 testes da C35. |
| Android TV emulado | 84 na suíte principal e 8 nos painéis e controle, todos aprovados. |
| Atualização da C34 | Seis combinações das políticas HTTP e estado de DNS. Em cada uma foram verificadas instalação inicial, atualização, reabertura e reinício do sistema. Foram conferidos três perfis, históricos, favoritos, progresso, permissões, buffer, controles e diário. |

O GitHub concluiu a compilação na terceira execução da mesma revisão. Na primeira rodada Android, em ASK com DNS ativo, o processo de instrumentação terminou na etapa pós-reinício antes de registrar o teste. O arquivo de falha não forneceu a pilha. As três etapas anteriores tinham passado. A reexecução da tarefa na mesma revisão completou as quatro etapas. O resultado final cobre 24 etapas, sem contar novamente as repetições. O [resumo dos XML](C35/validacao/results.json) e a [comparação nominal](C35/validacao/cobertura.json) permitem conferir os totais.

O GitHub Actions assinou o APK com o fluxo protegido `tcl-signing-v3`. A conferência verificou pacote `com.nuvioplus.tv.tclp755`, versão e revisão, 28 bibliotecas ELF32 ARM idênticas à C34, mesmo certificado, assinaturas v2 e v3 e alinhamento. A comparação do APK antes e depois da assinatura conferiu 1100 entradas de conteúdo. O APK baixado pela URL pública foi idêntico ao assinado e passou novamente pela verificação.

- SHA-256 do APK publicado de 72733169 bytes `500c667606f4b4e07ec58e4fc2e51ce6a59000792c9c56edccb6ba0f34d49cc9`
- [Recibo de verificação](C35/validacao/recibo.json) e [registro da publicação](C35/validacao/publicacao.json)
- [Identificadores e hashes dos artefatos](C35/validacao/artefatos.tsv). Os artefatos temporários do GitHub têm retenção limitada.
