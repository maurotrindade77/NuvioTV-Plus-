# NuvioTV Plus para TCL P755 · Candidato 39

[Baixar o APK da C39](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-39/NuvioTV-Plus-TCL-P755-Candidato-39.apk) · [Publicação](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-39) · [Investigação da C38](INVESTIGACAO-TCL-P755-C39.md)

**1.2.0-beta.4-tcl-c39**, código **1124**, pacote `com.nuvioplus.tv.tclp755`. O certificado é o mesmo da C38. Instale por cima da versão anterior. As medições abaixo são de laboratório, com mídia sintética. A validação física da C39 na TCL P755 está pendente.

**O que muda para quem assiste** — Se a transmissão ao vivo estiver tocando normalmente e você escolher outra fonte no painel, a C39 pergunta antes de sair. O foco inicial fica em **Manter fonte atual**. Pressionar OK nessa opção mantém a reprodução e fecha o painel. Voltar cancela a pergunta. Para fazer a troca, escolha **Trocar de fonte**. A confirmação ocorre antes de abrir a outra transmissão, quando ainda não se sabe se haverá correspondência. Ela também pode aparecer quando a outra fonte teria mantido a cena.

**Ainda há risco ao confirmar.** O recuo de aproximadamente 42 s e os avanços na volta continuam reproduzíveis quando a nova fonte não permite identificar a cena com segurança. Se aparecer o aviso, use **Fontes → Voltar à fonte anterior**. A opção depende de uma identificação única da fonte anterior na lista atual, no mesmo perfil e vídeo. Ela recupera a fonte, sem garantia de voltar ao segundo que estava na tela.

## O que foi preservado

- Buffer de 15 / 45 / 5 / 3 s, histórico de 0 s, memória nativa e gerenciamento automático de 200 MB, DNS Cloudflare. A C39 não redefine as preferências de quem atualiza.
- Recuperação na mesma fonte antes de buscar outra, troca automática sem diálogo, seleção de vídeos sob demanda, navegação durante a busca, sincronização e limpeza de diagnósticos da C37 e C38.
- Na confirmação manual, o aplicativo descarta a proposta se o perfil, o vídeo, a geração da lista ou a fonte de origem mudar, ou se o objeto de destino sair da lista. A confirmação exige reprodução ao vivo ativa, sem espera de buffer ou erro, e um endereço diferente.

## Como o player identifica a cena

Na ida, a C38 já reconhecia vários segmentos menores dentro de um maior. Na volta, a C39 também compara o resumo SHA-256 de um segmento MPEG-TS completo de até 2 MiB com os bytes de **dois a oito** segmentos menores que o player carrega em sequência. A posição dentro do segmento de origem é preservada. Não há sondagem extra de rede nem armazenamento dos corpos completos para essa comparação.

O [reconhecimento inverso](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsReverseOverlap.kt) exige um grupo único com duração equivalente. Quando as duas listas oferecem horário de programa, ele restringe os candidatos com tolerância de 1 ms. O horário sozinho não autoriza uma busca. Antes de usar a posição, o player volta a conferir o grupo na lista aplicada e a margem de duas durações-alvo mais 1,5 s. Uma troca de lista incompatível, dados incompletos, lacunas ou bytes diferentes impedem a confirmação. Esse caminho não cobre toda transmissão, por exemplo recodificação, conteúdo criptografado ou múltiplas variantes.

Na primeira experiência em Android TV, o player ficou pronto antes do quinto segmento. Na revisão publicada, a troca manual sem modo de túnel pode aguardar até 800 ms adicionais quando um grupo inverso elegível já está em leitura. A espera se encerra antes se não houver progresso de 64 KiB em 400 ms. Não se bloqueia a interface nem se faz uma correção tardia com a nova cena já em reprodução. As margens da C38 foram mantidas.

| Leitura dos diagnósticos | O que se pode concluir |
| --- | --- |
| `VERIFIED` e `reverse=MATCH` | A C39 usou uma correspondência validada. Para conferir o efeito, compare também a cena antes e depois da troca. |
| `LIVE_UNMATCHED`, `NO_UNIQUE_GROUP`, `NOT_LOADED`, `PARTIAL` ou `MISMATCH` | Não houve prova utilizável. Os detalhes distinguem ambiguidade, grupo não lido, leitura parcial ou divergência. |
| `MULTIVARIANT` ou `NO_CAPTURE` | A leitura não era elegível para o reconhecimento de bytes ou faltou material de origem. |
| `SHORT_TAIL` ou `SHORT_CANDIDATE` | Faltou conteúdo após o ponto avaliado. Um candidato rejeitado antes da comparação de bytes não é prova de cena. |
| `PRIOR_BOUNDARY` e `USER_DELAY` | São decisões de fronteira anterior ou de atraso intencional. Não entram na contagem de correspondências exatas. |

## Medição das trocas

O laboratório usa um contador visual gravado na mídia. O deslocamento é a diferença entre o primeiro marcador amostrado com áudio e vídeo em andamento na nova fonte e o instante do programa no comando de troca. Valor negativo indica repetição. Valor positivo pode incluir o avanço normal até a amostra. A espera é o tempo do comando à retomada conjunta. São medidas diferentes. Os ensaios de reprodução acionam o player diretamente. O tempo de escolha no diálogo não entra na medição.

Os arquivos da [primeira rodada](C39/validacao/primeira/cenas.csv) e da [segunda rodada](C39/validacao/segunda/cenas.csv) registram 98 trocas cada, incluindo os dois aplicativos. Nas comparações pareadas, A identifica a C38 e C a C39. As ordens ACCA e CAAC alternam as versões no mesmo emulador. As 72 comparações incluem 24 por condição. Os demais registros incluem percursos longos e testes de controle.

| Cenário pareado | Confirmações C38 | Confirmações C39 | Deslocamento mediano C38 | Deslocamento mediano C39 |
| --- | ---: | ---: | ---: | ---: |
| Atraso intencional | 23/24 | 24/24 | +0,291 s | +0,466 s |
| Trecho em comum | 24/24 | 24/24 | +0,385 s | +0,432 s |
| Sem correspondência utilizável | 0/24 | 0/24 | −41,983 s | −41,861 s |

Em três das 48 confirmações da C39, o primeiro marcador ficou mais de um segundo à frente, com máximo de 1,498 s. A confirmação identifica a posição equivalente, sem assegurar a apresentação do mesmo quadro. A retomada da C39 demorou mais em 38 dos 72 pares. A mediana da diferença de espera foi **+47 ms**, com +66 ms e −22 ms nas duas rodadas. Os resultados não sustentam uma promessa de retomada mais rápida.

**Por que o recuo persiste** — No cenário de ida sem correspondência, o destino anuncia duas variantes e a cena equivalente teria de 2,438 a 3,554 s de conteúdo depois dela. A margem mínima é 31,5 s. O ponto padrão da outra fonte fica a 45,045 s do fim. Mesmo que a cena fosse identificada, usá-la imediatamente violaria a margem. Aplicar uma compensação fixa de 42 s criaria risco de travamento ou de salto em outras janelas.

**O que aconteceu nas voltas** — Sem horário comum nem grupo único lido a tempo, a C39 ainda avançou 36,01 e 36,15 s nas voltas diretas e 47,49 e 47,25 s no segundo comando das idas e voltas. O destino iniciou na posição padrão. A confirmação manual permite evitar a saída de uma fonte saudável. Uma vez aceita a troca, o aplicativo não tem como reconstruir a parte ausente do programa.

### Retorno com segmentos divididos

O teste adicional usa o mesmo conteúdo sintético, com uma indicação de início pelo publicador para que o carregamento normal passe pelos cinco segmentos. É uma situação diferente dos retornos históricos. O controle negativo desloca o relógio do destino em 3,003 s.

| Teste | C38, rodada 1 / 2 | C39, rodada 1 / 2 | Decisão da C39 |
| --- | ---: | ---: | --- |
| Grupo disponível e horário coerente | −5,522 / −5,835 s | +0,371 / +0,032 s | Confirmado nas duas |
| Horário deslocado | −5,969 / −6,107 s | −6,428 / −6,225 s | Rejeitado nas duas |

Consulte os registros de [contraprova 1](C39/validacao/primeira/contraprova.json) e [contraprova 2](C39/validacao/segunda/contraprova.json). No controle negativo, rejeitar a equivalência não elimina o deslocamento da posição padrão. Em cada rodada houve ainda quatro casos de fronteira anterior por versão. Eles ficam separados das confirmações exatas.

Os ensaios com erros de segmento incluíram perda persistente e recuperação tardia. Os seis controles prolongados de falha da C39 nas duas contraprovas retomaram áudio e vídeo após o último erro. No conjunto das duas versões, três de 12.057 amostras da primeira rodada não informaram resolução de entrada. O arquivo dessa rodada foi gerado em modo descritivo, preservando as lacunas. Todas as 12.451 amostras da repetição informaram a resolução. Nenhuma amostra com formato conhecido mostrou resolução diferente de 1920 × 1080, nem houve velocidade diferente de 1×. Essa medição não cobre qualidade de transmissões reais.

## Reinício e encerramentos no Android TV

Nas duas rodadas foram **6/6 migrações por rodada** de 1123 para 1124, cruzando três políticas HTTP com DNS ligado ou desligado. Cada migração inclui instalação inicial, atualização, reabertura e reinício do emulador. Foram conferidos três perfis, dados isolados, recentes, favoritos, posições, preferências, permissões e registros. A execução foi em FullDebug x86_64, Android TV API 36. O APK publicado é FullRelease ARM32.

A espera pela fila de broadcasts ociosa continuou ativa, seguida da confirmação de usuário desbloqueado, pacotes, executor e estabilidade do sistema. Nas 12 execuções, a espera pela fila levou de 5,56 a 18,66 s. Entre a vinculação do processo pelo sistema e a entrada em `attachBaseContext`, os intervalos chegaram a 9,06 s na primeira rodada e 6,30 s na segunda. Não houve ANR nem falha nativa registrada nessas migrações. Na C38 os dois casos com ANR tinham levado 17,61 e 17,96 s nesse intervalo. A diferença é uma pista de investigação, sem demonstrar causalidade.

O [coletor](../../../scripts/c17/restart.py) associa o diagnóstico ao mesmo ciclo de inicialização, intervalo e processo. Se a associação for ambígua, a causa fica indeterminada. Quando disponíveis, registra a categoria do ANR, a extensão do prazo de inicialização, o multiplicador de tempo do Android, motivo de saída, sinal nativo e módulos permitidos. Não salva o relatório bruto de falha. Os novos marcos de criação e configuração de memória do aplicativo são de depuração.

Houve **um encerramento separado** na [primeira execução prolongada](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52027024756/job/160864627653). Os testes de reprodução e de cabeçalho tinham acabado. Após restaurar tamanho, densidade e escala da tela, o Android anunciou o teste do temporizador na escala 0 e retornou `Process crashed`. Esse registro não distingue erro Java, falha nativa, ANR ou outra causa. Na repetição, o laboratório passou a confirmar a fila ociosa também nesse ponto e a coletar os eventos de cada processo. O [temporizador](C39/validacao/segunda/temporizador.json) passou com escalas 0, 0,5 e 1, sem incidentes registrados. Esse resultado não permite concluir que a falha anterior foi corrigida ou que ocorreu na TCL física.

## Validações e tentativas

| Verificação | Resultado |
| --- | --- |
| [FullDebug e FullRelease](C39/validacao/cobertura.json) | 4.231 e 854 aprovados, todos os aprovados da C38 mais cinco em cada conjunto. Um teste de depuração que requer uma URL externa permanece ignorado. |
| [Interface e migrações](C39/validacao/results.json) | 97/97 testes instrumentados em cada uma das duas execuções com controle remoto. O teste novo abre a pergunta com OK e verifica foco, permanência e troca. |
| Cabeçalho e temporizador | Oito combinações de versão, resolução e tamanho de fonte. Três escalas do temporizador na C39. |
| [Reconhecimento local](C39/validacao/retornos.csv) | 16 retornos históricos de C32 a C38, derivados de dois grupos de mídia distintos. Acerto em 16 reconstruções com dados completos e rejeição em 112 controles, inclusive as leituras históricas sem complementação. |
| [Coletor do emulador](../../../scripts/c17/test_restart.py) | 11 testes locais aprovados, incluindo identidade de processo, privacidade, fila ociosa, ANR e sinal nativo. |
| [APK](C39/validacao/recibo.json) | 72.757.745 bytes, assinaturas v2 e v3, mesmo certificado da C38, 28 bibliotecas ARM32 idênticas e 1.100 entradas de conteúdo iguais antes e depois de assinar. |

Na rodada preliminar, o teste JVM registrou uma exceção pendente antes de um teste de cache. No controle da C38, uma execução não alcançou a injeção programada do erro HTTP. Na primeira tentativa de compilação da revisão final, o Maven Central respondeu HTTP 429. A compilação foi repetida sem mudança no código. O ensaio da interface que usava um toque simulado não encontrou o diálogo. O [teste revisto](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/38087f72e4f4b5d165e57416f78a7f8f44bb50e4) aciona o cartão pelo controle e aguarda a janela do Android, sem atribuir foco aos botões do diálogo. Nenhuma dessas tentativas foi contabilizada como aprovação.

A tag aponta para [bd609d8cc](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/bd609d8cc970304ce75b6251cec6d2c83e49e3d4), a revisão compilada. As mudanças posteriores até [b27d18f64](https://github.com/maurotrindade77/NuvioTV-Plus-/compare/bd609d8cc970304ce75b6251cec6d2c83e49e3d4...b27d18f646157665d4fd23ec7197a988c13797d9) afetam exclusivamente o teste instrumentado e scripts de laboratório. A primeira bateria teve falhas de interface e de temporizador descritas acima. Os registros dos ensaios de reprodução concluídos foram mantidos separadamente.

[Compilação](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52027021967) · [Primeira bateria](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52027024756) · [Controle remoto](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52029005140) · [Segunda bateria](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52030730675) · [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52032667315) · [Envio do APK](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52032817752) · [Como reproduzir](C39/validacao/README.md)

SHA-256 do [APK publicado](C39/validacao/publicacao.json) — `e70d9bc24763b9a14037fc00234cbe7e63581ab8722b1f1c7f1fe0917f72c1d9`

## Teste físico na TCL P755

1. Instale sobre a C38 e confira a versão nas configurações. Guarde os diagnósticos de que precisar antes de limpar os registros do perfil.
2. Em ESPN e SporTV, deixe a fonte 01 tocar por um minuto. Escolha a 03, confirme **Manter fonte atual** e verifique se a transmissão continua. Abra novamente e confirme **Trocar de fonte**. Repita de 03 para 01.
3. Use o relógio do jogo ou uma fala identificável para separar os segundos de espera dos segundos repetidos ou pulados. Se houver aviso, teste **Voltar à fonte anterior**.
4. Guarde as linhas `SOURCE HLS` e `SOURCE` da mesma sessão, o horário, o canal e a direção da troca. Remova endereços privados e credenciais antes de compartilhar. Se o app encerrar, anote se foi após ligar a TV, trocar de fonte ou usar outro comando.
