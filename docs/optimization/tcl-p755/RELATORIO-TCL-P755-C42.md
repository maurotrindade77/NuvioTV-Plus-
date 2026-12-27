# NuvioTV Plus C42 para a TCL P755

[Baixar o APK da C42](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-42/NuvioTV-Plus-TCL-P755-Candidato-42.apk) · [Pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-42) · [Guia de teste e diagnósticos](C42/README.md) · [Método e dados](C42/validacao/README.md)

A C42 permite **verificar antes de trocar** de uma fonte ao vivo saudável. Quando a verificação não encontra uma cena segura, o espectador pode continuar assistindo à origem. Isso evita uma troca arriscada naquela tentativa. A troca direta e a recuperação automática ainda podem repetir ou perder conteúdo. Não há medição com o BestCine real nem com uma P755 física nesta entrega.

## O que muda para o espectador

- **Fontes → Verificar antes de trocar** aguarda o resultado com a origem tocando. O foco inicial continua em **Manter fonte atual**. É possível cancelar. Uma tentativa recusada não deve disparar a troca, encerrar a sessão ou cancelar a recuperação em andamento.
- Se a evidência já tiver expirado, selecionar a verificação permite uma nova consulta. A C42 não reaproveita o resultado antigo. Se o prazo restante for muito curto, a decisão é manter a fonte.
- **Pular trecho repetido** pode aproveitar parte do trecho comprovado quando o ponto exato cair perto demais do fim da janela. Exige benefício de pelo menos 2 s, dentro do próprio segmento confirmado e sem ultrapassar o instante assistido. O controle permanece manual.
- A C42 também aceita um mestre HLS com uma única variante de vídeo e uma lista de mídia HTTPS compatível na mesma origem. Não seleciona automaticamente entre várias qualidades. Mantém as restrições de credenciais, parâmetros, cabeçalhos, redirecionamentos e conteúdo protegido da análise antecipada.
- **Voltar à fonte anterior**, a recuperação prioritária da mesma fonte, os fluxos de filmes, séries e animes e as preferências da C41 foram preservados. A atualização não redefine buffer, memória ou DNS. Referência para esta TV em 15/45/5/3 s, histórico 0 s, memória nativa, gerenciamento automático de 200 MB e DNS Cloudflare.

## Evidência, custo e limites

A análise exige reprodução ao vivo em curso, contexto estável, segmento de origem capturado e pelo menos 2,5 s de buffer. A escolha verificada requer o player interno sem túnel. Antes de trocar, a C42 captura outra vez a posição, compara identidade, tamanho, relógio e conteúdo de origem e exige pelo menos 800 ms disponíveis dos 1.600 ms originais. Escolhemos essa reserva conservadora com base no limite de partida passiva. Ainda é possível que os corpos tenham mudado ou que a evidência expire durante a abertura, após a saída da origem. O player revalida a janela e o conteúdo completo. Se a confirmação falhar, pode iniciar na posição padrão.

Cada consulta tem limite de 12 requisições, 2 MiB de corpos lidos e validade de 1.600 ms desde o início. Uma segunda consulta depende de comando explícito após expiração. O total das duas pode chegar a 24 requisições e 4 MiB. Esses valores não incluem a leitura normal do player. A validade não garante que o cancelamento da conexão termine nesse intervalo.

Nos [48 ensaios HTTPS locais](C42/validacao/local/resultados.csv), com duas linhas do tempo e dois sentidos de retorno, houve 13 posições confirmadas e corretas, sendo 4 diretas, 4 via mestre, 4 após atualização da janela e 1 com conexão fria. Houve 31 casos sem abertura simulada do destino, sendo 16 por variantes ou endereços recusados, 4 por mutabilidade e 11 por tempo insuficiente ou expirado. Em mais 4, os bytes foram alterados após a análise e a confirmação foi rejeitada na leitura. Nenhuma posição errada foi aceita nesse conjunto. Os maiores valores por consulta foram 10 pedidos e 1.262.968 bytes. As esperas de 805 e 1.620 ms simulam escolhas tardias. A mediana da consulta foi de 454 ms para lista direta e 504 ms via mestre nos grupos de quatro casos.

O controle HTTPS de 32 casos de cada versão confirmou 26 posições por versão, com 4 divergências de conteúdo, 1 captura ausente e 1 expiração em cada. Também foram reconferidos 120 relógios de vídeo, 260 casos da C40 e 528 da C41. O [resumo](C42/validacao/local/resumo.json) se refere ao leitor real com servidor local e decisão de abertura simulada. A disponibilidade de análise no BestCine depende da forma do endereço, da autenticação e do conteúdo de cada transmissão.

## Trocas no Android TV

Dados de FullDebug x86_64, API 36, com mídia sintética. [Primeira rodada](C42/validacao/cenas.csv) com 98 trocas, [segunda](C42/validacao/replica.csv) com 72 e [auditoria adicional](C42/validacao/retorno2.csv) com 10. São 180 observações, 90 por versão. Os cenários automáticos exercitam o player, sem selecionar o novo botão. Não medem a frequência de cliques, recusas, cancelamentos ou aceites de risco do usuário. O teste de interface separado injetou expiração e depois ambiguidade, observou duas consultas e zero seleções e conferiu o retorno do foco.

| Cenário | C41 | C42 |
|---|---:|---:|
| Confirmações nos dois grupos com trecho comum, duas rodadas | 48/48 | 48/48 |
| Recuo mediano com margem insuficiente, rodada 1, 12 por versão | −41,67 s | −41,65 s |
| Recuo mediano com margem insuficiente, rodada 2, 12 por versão | −41,81 s | −41,67 s |
| Retorno direto sem pré-verificação, uma observação por versão | +36,16 s | +36,41 s |
| Retorno depois de ida e volta, uma observação por versão | +47,26 s | +45,17 s |

O deslocamento visual usa os marcadores antes do comando e após o avanço conjunto na nova fonte. Em 24 idas da C42 com reserva insuficiente, a cena equivalente estava a cerca de 2,9 s do fim da janela. O player exigia 31,5 s e a posição padrão ficava 45,045 s atrás do fim. Isso explica a ordem de grandeza do recuo. O salto manual parcial não autoriza atravessar outros segmentos sem evidência e não foi demonstrado como correção desse caso extremo. Não aplicamos uma compensação fixa.

### Retorno com segmentos correspondentes

No retorno passivo `ba-proof`, com indicação da posição pela publicação sintética e sem pré-verificação do diálogo, o resultado variou. O intervalo de leitura abaixo vai da primeira requisição do segmento 55 à primeira do 59. São medições do servidor de teste, distintas do tempo interno de decisão do player.

| Rodada | C41 | C42 |
|---|---|---|
| [Primeira](C42/validacao/retorno1.csv) | Confirmado, +0,25 s, pedidos em 656 ms | Parcial, −5,21 s, pedidos em 1.408 ms |
| [Repetição](C42/validacao/retorno2.csv) | Confirmado, +0,71 s, pedidos em 661 ms | Confirmado, +0,17 s, pedidos em 611 ms |

A primeira C42 registrou `reverse=PARTIAL` e `open=NONE`. No mesmo caso da repetição, registrou `reverse=MATCH` e `open=NONE`. A diferença é compatível com uma leitura tardia diante do limite passivo de 800 ms. A janela também avançou no primeiro ensaio. Não é possível isolar a causa com duas observações. O ensaio `ba-clock`, sem leitura completa dos corpos equivalentes, não registrou confirmação em nenhuma versão.

O ensaio isolado [C41ReturnAndroidTest](C42/validacao/retorno-android.txt) exige as leituras 55 a 59 e posição de 15.322 ms quando a evidência é válida. No controle expirado, exige rejeição e posição padrão. Ele verifica o carregador do ExoPlayer em condições controladas. O cenário de retorno passivo mede o player durante a reprodução. Nenhum dos dois demonstra por si só uma troca verificada completa no BestCine.

### Variação na retomada

[Tempos por ordem e por par](C42/validacao/tempos.json). No cenário com atraso intencional, o acréscimo histórico de 287 ms entre C40 e C41 é a diferença de duas medianas. A mediana das diferenças pareadas foi +205,5 ms. Em 6 dos 12 pares a C41 demorou mais. Separadas por ordem de execução, as diferenças de medianas foram +1.058,5 e −200,5 ms.

| Retomada conjunta, 12 pares por linha | C41 | C42 | Diferença das medianas | Mediana das diferenças |
|---|---:|---:|---:|---:|
| Atraso, rodada 1 | 2.020 ms | 1.970 ms | −50 ms | −41,5 ms |
| Atraso, rodada 2 | 1.587,5 ms | 1.653,5 ms | +66 ms | +104,5 ms |
| Trecho compartilhado, rodada 1 | 1.438,5 ms | 1.356 ms | −82,5 ms | +2 ms |
| Trecho compartilhado, rodada 2 | 1.313,5 ms | 1.553,5 ms | +240 ms | +205,5 ms |
| Margem insuficiente, rodada 1 | 1.665 ms | 1.702 ms | +37 ms | +142,5 ms |
| Margem insuficiente, rodada 2 | 1.396,5 ms | 1.507,5 ms | +111 ms | +191,5 ms |

O aumento de 287 ms não se repetiu de modo consistente. As duas rodadas de margem insuficiente tiveram diferenças positivas e merecem acompanhamento. O tempo de interação e de nova consulta do botão não entra nesses números. É preciso medir na TV separadamente a espera para trocar e a quantidade de cena repetida ou perdida.

## Validação e tentativas anteriores

- [Compilação, tentativa 2](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52153586717/attempts/2) com 4.255 testes FullDebug e 878 FullRelease aprovados. Continuou ignorado um teste Debug de taxa de quadros que depende de uma URL externa. Os [XML comparados por classe e método](C42/validacao/cobertura.json) preservam todos os aprovados da C41 e acrescentam oito testes por configuração.
- [Laboratório principal](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52151954714) com 17 trabalhos executados e aprovados, 98 aprovações de interface e seis migrações da C41 com reinício. Foram conferidos os perfis, preferências, favoritos, retomada e as políticas BLOCK, ASK e ALLOW com DNS ligado e desligado. A prontidão após reinício variou de 6.319 a 8.286 ms. Sem ANR nem falha nativa registrados nesses seis casos. As escalas 0, 0,5 e 1 do temporizador também passaram. [Resumo dos testes](C42/validacao/testes.json).
- [Comparação repetida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52154125848) e [auditoria de retorno](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52157600882). A [tentativa anterior da comparação](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52153624641) teve ADB desconectado antes da medição e foi interrompida. Limitamos a repetição aos dois comandos idempotentes de preparação da tela, antes dos ensaios cronometrados.
- A [primeira compilação](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52151951350) teve três falhas nos novos testes de lista mestre. A simulação JVM de Android não tratou o campo CODECS ausente. Declaramos CODECS nos dados do teste. O ensaio HTTPS com classes Android mantém o caso sem CODECS. Na [tentativa seguinte](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52153586717/attempts/1), o executor acusou UncaughtExceptionsBeforeTest antes de um teste de reprodução Emby. A repetição da mesma revisão passou sem excluir testes. A origem da exceção continua indeterminada.

## Proveniência e instalação

A revisão do APK é `29fac4b50d69e1940efb59d77d3d581cc9235753`. O laboratório principal usou `bc1b4c90c18fddd52c3de1092c97f201c889059b`, a segunda comparação `cab59778dee261a89ede6548b6aa988232d5f3eb` e a auditoria `cfb47d074836a6b1ab1bf3889aa79bcfdc61b4a3`. O código de produção e a configuração de versão são iguais. Entre as revisões mudaram apenas os dados de teste JVM, a preparação do emulador e a documentação. O controle é a [C41](RELATORIO-TCL-P755-C41.md) de revisão `80cccdcc1cb17b420ff0b27d84edd863d68eb6fe`.

| Propriedade | C42 |
|---|---|
| Pacote | com.nuvioplus.tv.tclp755 |
| Versão | 1.2.0-beta.4-tcl-c42, código 1127 |
| Arquitetura | armeabi-v7a |
| Tamanho | 72.794.609 bytes |
| APK SHA-256 | `1a33c675f53119858fc5fbf55395c28f257c7a4fb0ab5c228b3b718823885cd5` |
| Certificado SHA-256 | `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d` |

[Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52160040707) · [Anexação pelo Actions](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52160212858) · [Recibo](C42/validacao/recibo.json) · [Publicação](C42/validacao/publicacao.json)

Conferidos o alinhamento, as assinaturas v2 e v3, o certificado da C41, as 28 bibliotecas ARM idênticas e as 1.100 entradas de conteúdo do APK antes e depois da assinatura. O download público foi comparado byte a byte com o arquivo assinado. Instalar sobre a C41, sem remover o aplicativo nem apagar dados. A validação física prioritária é testar ESPN e SporTV do BestCine nos dois sentidos, conforme o [roteiro para a P755](C42/README.md).
