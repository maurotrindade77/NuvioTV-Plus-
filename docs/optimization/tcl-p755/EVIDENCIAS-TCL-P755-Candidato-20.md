# NuvioTV Plus para TCL P755 · Candidato 20

[Baixar APK ARM32](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-20/NuvioTV-Plus-TCL-P755-Candidato-20.apk) · [Pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-20) · [Recibo](C20/recibo.json) · [Comparação do código](https://github.com/maurotrindade77/NuvioTV-Plus-/compare/0f57e118f6e3a5b9816285456e9ddbc0df67a770...602b5535c86d349650cb0c1c6253e39ff72ccf0b)

A C20 atualiza o banco local da C19. Instale o APK por cima, sem desinstalar nem limpar dados. O mesmo pacote e o certificado original permitem a atualização pelo Android. A migração em emulador preservou os dados sintéticos e a preferência nos dois estados. A instalação do binário de distribuição em hardware ARM32 ainda depende de validação física.

| Identidade | Valor |
|---|---|
| Branch e tag leve | `nuviotv-tv-p755` · `tcl-p755-candidato-20` |
| Revisão do APK | `602b5535c86d349650cb0c1c6253e39ff72ccf0b` |
| Controle C19 | `0f57e118f6e3a5b9816285456e9ddbc0df67a770` · 1104 |
| Versão | `1.2.0-beta.4-tcl-c20` · 1105 · FullRelease minificada |
| Pacote e ABI | `com.nuvioplus.tv.tclp755` · `armeabi-v7a` · 28 binários ELF32 ARM |
| Arquivo | `NuvioTV-Plus-TCL-P755-Candidato-20.apk` · 72.471.025 bytes |
| SHA-256 do APK assinado | `ee9ac187f6b7c4065b006d0ea76b85e85f3ae580c335699d233ca58341b4f7a2` |
| SHA-256 do certificado | `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d` |

## Como interpretar o painel

Em **Ajustes → Reprodução → Consumo de dados**, use OK para abrir um período ou o histórico. Os totais mostram o perfil atual. Hoje, semana, mês, doze meses e ano se sobrepõem. Somá-los contaria o mesmo conteúdo várias vezes. O gráfico mostra o mês atual e os onze anteriores. A pausa da coleta vale para a TV inteira.

- **Sem dados** indica ausência de histórico ou um período anterior à coleta. **Sem medição** indica falta de observação confiável.
- **Parcial** acompanha o volume conhecido quando existe uma lacuna. Uma pausa antiga sem datas afeta apenas o trecho entre o início registrado e o corte da migração. A tela identifica a cobertura anterior incerta. Pausas novas usam intervalos com início incluído e fim excluído.
- **Medido** indica cobertura completa na camada observada. Um período completo sem tráfego pode ter zero. Uma URL elegível, por si só, não comprova leitura. Há uma redundância visual no detalhe completo, que exibe “Medido · Medido”.
- A **média de mídia recebida** divide os bytes por sessão pelo tempo monotônico observado, com a conversão `bytes × 8 ÷ (milissegundos × 1.000)`. A preparação, o buffering e a pausa comum do vídeo entram no tempo observado. A coleta desligada fica fora. Leituras paralelas compartilham o denominador. O tempo assistido conta apenas a reprodução com saída confirmada.
- 12 MB em 12 s observados e 8 s assistidos resultam em **8,00 Mbps**. Uma taxa positiva inferior a 0,01 aparece como **< 0,01 Mbps**. Falta de duração válida, registro da C19, visita parcial ou rota incerta deixam a média indisponível. A taxa não indica velocidade contratada nem bitrate nominal.

![Detalhe em português em 720p ampliado](C20/ui/c20-720-large-detail.png)

[Resumo](C20/ui/c20-1080-summary.png) · [Histórico](C20/ui/c20-1080-history.png) · [Gráfico](C20/ui/c20-1080-large-months.png) · [Capturas do sistema Android TV](C20/ui/)

## Persistência, controle e privacidade

O SQLiteOpenHelper executa a alteração v1 → v2 em transação no mesmo `playback_usage.db` do diretório privado sem backup. A versão 2 mantém os valores inteiros, adiciona tempo observado e motivo, reserva uma posição imutável na abertura e diferencia bytes pendentes, falha encerrada e abandono sem confirmação. Depois do encerramento, os lançamentos são consolidados por dia. A limpeza de títulos preserva os totais. A exclusão do perfil impede a reaplicação de lotes antigos. O recorte de retenção parte do primeiro dia de 13 meses atrás. Quando o processo morre, a C20 preserva o último lote confirmado e trata o trecho interrompido como incerto.

A preferência é carregada em segundo plano. A leitura se inicia apenas com estado ativo. O instante da mudança da preferência permite reconciliar o intervalo aberto no banco. O escopo usa perfil, conta e vínculo. A geração invalida ações obsoletas. O gravador consolida instantâneos cumulativos, com até 128 visitas na memória e 64 comandos em canal separado. Falhas indicam indisponibilidade no medidor. O intervalo de referência é de 30 segundos, além das transições. Uma queda antes do primeiro commit pode perder um lote em memória. Não há garantia de perda zero no caso de desligamento abrupto.

O agregado **Aplicativo nesta TV** é restrito ao perfil principal da conta correspondente e mostra RX, TX e total do próprio UID. Pode incluir rede local e outros perfis. Não some o agregado aos títulos. A base é reiniciada após troca de conta, reinício, pausa, quebra de monotonicidade, limpeza ou amostra inválida. A opção de limpar o intervalo é independente dos dados por perfil.

| Rota | Interpretação |
|---|---|
| Media3 em HTTP(S) elegível, inclusive link direto do TorBox | Corpos de mídia observados pelo leitor, incluindo playlists, segmentos, áudio e chaves que passem pela mesma rota. Uma transferência repetida da rede conta novamente. Cabeçalhos e custo da operadora podem divergir. |
| Cache, capas, catálogo, DNS e login | Releitura de cache e tráfego alheio ao título não entram em seu volume. |
| Legenda externa roteada | Corpo completo medido uma vez. Interrupção gera motivo de cobertura incompleta. |
| MPV, RTSP, arquivos, torrent local, Usenet, proxies locais e player externo | Sem atribuição segura do tráfego por título. Em troca de motor, conservar o conhecido e sinalizar a limitação. Um proxy remoto que se apresente como HTTP(S) comum pode ser indistinguível da mídia direta. |

Nenhum serviço permanente, permissão de uso de outros apps ou sondagem de banda foi acrescentado. Os endereços locais do laboratório são aceitos somente na instrumentação de depuração. O certificado efêmero é confiado pelo cliente HTTPS do teste. As políticas de TLS, DNS, buffers, cache, recuperação, autenticação e seleção de qualidade de produção foram preservadas.

## Matriz de verificação

[Investigação inicial e comandos](C20/investigacao.md) · [Esquema anterior](C20/schema-1.json) · [Esquema após o DDL](C20/schema-2.json) · [Instalações](C20/upgrades.csv) · [Métodos](C20/methods.csv)

| Caso | Estímulo e evidência observada |
|---|---|
| Contrato 1–8 | 903.000 B de mídia e 420.000 B excluídos. Quatro intervalos totalizaram 1.000.000 B, com 125.000 B locais sem acréscimo. Repetição de rede e cancelamento seguido de releitura deram 1.125.000 B em cada cenário. |
| Contrato 9–16 e 20 | Dez itens, 11 GB de A e 200 B isolados de B. Três tentativas na mesma visita. 600 B e 7 B após a falha. Lote repetido e rollback mantiveram 607 B. A atualização tardia preservou a ordem e separou 640 B assistidos de 7 B sem reprodução. |
| Contrato 17–19 e 21–24 | Semana, ano e janela móvel de 4, 7 e 127 B. Delta válido de 70 B, demais bases inválidas sem delta. |
| T01–T02 | Atualização real instrumentada sobre 1104 usando o mesmo app de teste, com 11.000 B, 10 títulos e preferência preservada na instalação 1105 e reabertura. Banco adicional com três proprietários, 30 títulos, marcas antigas e lote aberto. Exceção de disco cheio antes do commit manteve v1. Duas aberturas posteriores em v2 sem duplicação. |
| T03–T05 | Pausa entre domingo e segunda, limite exato em 00h00, duas pausas, perfil posterior, viradas de mês e ano, 29 de fevereiro, mudança de fuso e relógio regressivo. Os 53.361 pares de intervalos coincidiram com as interseções de conjuntos. Leituras HTTP de 230 e 417 B em dois dias somaram 647 B em uma visita. |
| T06–T08 | 4 MB ativos, 2 MB suspensos e 6 MB ativos resultaram em 10 MB, 10 s e média indisponível. Duas transferências concorrentes geraram 8,00 Mbps após reabertura. Casos de 8,00, 100,00, abaixo de 0,01, zero, duração nula e limite de Long cobertos na JVM. |
| T09 | Horas idênticas e diferentes com a visita 0 ativa preservaram a lista 10 a 1. Limpar detalhes e receber outro lote não restaurou títulos. |
| T10–T11 | Controle, OK, Voltar, mês sem dados, histórico vazio, um e dez itens, mudança de conta com confirmação pendente, cancelamento e confirmação das três limpezas. A lista oriunda de onze visitas foi testada no banco. 16 capturas em pt-BR com escalas 1,0 e 1,25. |
| T12 | 2.048 atualizações enquanto o gravador estava bloqueado, com falta de espaço simulada. Uma transação recuperou os 2.048 B, perda observada de 0 B e atraso de 39 ms nessa simulação. Lotes anteriores ao commit e reaplicação após encerramento foram testados separadamente. |
| T13 | Preferência padrão, migração e reinício sem o executor que força estado. No controlador real, pausa e retomada no mesmo player resultaram em 2.763.618 B conhecidos e cobertura parcial, em uma tentativa. |
| T14 | READY isolado, posição sem avanço, avanço de áudio em áudio puro ou túnel e quadro real exercitados na lógica de confirmação. Vídeo real nos ensaios Media3. Falha definitiva separada dos bytes pendentes. Não se criou pré-carga artificial nem se validou túnel em hardware TCL. |
| T15 | Isolamento de contas, vínculo, visitante e recriação, proteção das ações e do intervalo por UID. Testes de base ausente, queda de RX ou TX e troca de inicialização. |
| T16 | DASH HTTPS decodificado, 11 corpos com 90.477 B, legenda de 8 B e segunda legenda interrompida. HLS adaptativo e MP4 progressivo, respostas 200, 206, 403 e 406, redirecionamento, leitura paralela, cancelamento, cache e limitação local. Não há atribuição comprovada nos motores opcionais. |

## Ensaios e escopo da comparação

A = C19 ligada, B = C19 pausada, C = C20 ligada e D = C20 pausada. Cada bloco usa um único Android TV API 36 x86_64, os mesmos corpos de mídia e o mesmo par de APKs por versão nas duas condições, com reinstalação limpa por rodada. A árvore de controle recebeu apenas a instrumentação e a mídia sintética. A comparação de abertura isolada verifica o leitor de transferência e confirma a visita de teste ao final. Nos blocos, na hora e no teste de alternância, o controlador de produção confirma a saída real. As verificações compararam o hash do APK instalado e do APK de teste, a revisão, o código, o instante e a preferência persistida e efetiva. A atualização usou outro caminho, sem gravar a preferência durante a migração.

[Identidades por rodada](C20/installed.csv) · [Mídia por executor](C20/media.csv) · [Eventos filtrados e compactados](C20/events.txt.gz) · [Transporte e decodificação](C20/transport.json)

| Suíte | Resultado | Comparação histórica |
|---|---|---|
| [FullDebug](C20/debug.xml) | 3.991 aprovados, 1 ignorado, 0 falhas | +9 aprovados. Permanece ignorado o teste externo de detecção da taxa de quadros de MP4 de serviço real. |
| [FullRelease dirigida](C20/release.xml) | 443 aprovados, 0 ignorados, 0 falhas | +9 aprovados |
| [Android TV](C20/android.xml) | 275 execuções finais aprovadas, 102 na C19 e 173 na C20, em 86 métodos distintos | A C19 publicada teve 180 execuções em 73 métodos, com outro controle e três condições. A seleção nova retém os métodos anteriores e acrescenta 13. |
| Primeira tentativa do lote de filmes A | 14 aprovados e 1 tempo limite em `c17MovieParallel` | O XML acima inclui essa tentativa. O lote inteiro de 15 passou em repetição com os mesmos limites. Total bruto de 290 execuções antes da contraprova de aberturas. |
| [Contraprova independente](C20/contraprova/android.xml) | 24 lotes adicionais aprovados, 12 por versão | A revisão final acumula 299 execuções válidas e 314 brutas ao incluir a tentativa substituída de 15 métodos. |

As validações FullDebug e FullRelease também passaram localmente. Os XMLs de distribuição são os do Actions. O XML da atualização foi normalizado a partir dos seis recibos do AndroidJUnitRunner. Os demais foram reduzidos por método sem pilhas, caminhos ou propriedades privadas. A tabela de métodos conta as execuções brutas de cada suíte original, incluindo a tentativa que precisou ser repetida.

### HLS saudável e custo por bloco

Aquecimento de 20 s e pelo menos 305 s de observação por condição. Oito sessões em cada executor, quatro em ordem direta e quatro em ordem invertida. O servidor de teste roda no processo medido. A CPU é o delta do tempo de CPU do processo em milissegundos dividido pelo intervalo monotônico em segundos entre as mesmas amostras. PSS inclui o processo inteiro. Amostras sucessivas do mesmo vídeo não são repetições independentes.

![Diferenças pareadas de CPU](C20/cpu.svg)

| Bloco | Ordem | C−A em ms/s | D−B em ms/s | (C−D)−(A−B) em ms/s |
|---|---|---:|---:|---:|
| ABCD | ABCD | −16,655 | +3,287 | −19,942 |
| ABCD | DCBA | +6,308 | +8,368 | −2,060 |
| BDAC | BDAC | −0,714 | −2,410 | +1,696 |
| BDAC | CADB | +0,542 | −0,577 | +1,119 |
| CADB | CADB | −8,529 | +20,989 | −29,518 |
| CADB | BDAC | +4,906 | +2,694 | +2,212 |
| DCBA | DCBA | −2,418 | −0,191 | −2,227 |
| DCBA | ABCD | +2,026 | +0,710 | +1,316 |

Na [primeira revisão](C20/primeira/contrasts.csv), a C20 ativa usou mais CPU em três dos quatro blocos nas duas ordens. O código de produção não mudou até a rodada final. Na [rodada final](C20/contrasts.csv), C−A mudou de sinal nos quatro blocos ao inverter a ordem. A comparação pausada também variou, sobretudo no bloco CADB, onde D−B caiu de +20,989 para +2,694 ms/s. A diferença entre ligada e pausada não isolou um custo uniforme. Não há base para anunciar ganho de CPU. O caminho pausado preserva o observador para retomar sem recriar a fonte e evita a consulta à tabela de transferências e ao relógio por pacote.

| Métrica em oito sessões por modo | A | B | C | D |
|---|---:|---:|---:|---:|
| Interrupções em mídia saudável | 0 | 0 | 0 | 0 |
| Quadros descartados no total | 1 | 1 | 1 | 1 |
| Menor reserva amostrada em ms | 18.744 | 18.842 | 18.900 | 18.703 |
| Maior PSS em KiB | 399.476 | 428.323 | 400.191 | 399.895 |
| Mediana da mudança de PSS em KiB | +2.136 | +2.506 | +2.522,5 | +2.294,5 |
| Bytes registrados por sessão | 17.963.517 | 0 | 17.963.517 | 0 |
| Abertura do painel em ms, mediana | 532,5 | 535 | 566,5 | 572,5 |
| Abertura do histórico em ms, mediana | 446 | 412 | 430 | 376,5 |

Em [32 navegações](C20/panels.csv), a montagem do painel da C20 levou cerca de 34 a 38 ms a mais na mediana. O histórico demorou menos na mediana. A tela foi montada com a leitura persistida após fechar a reprodução, separando o custo do painel do vídeo. O teste verificou um item quando a coleta estava ligada e nenhum quando pausada. A leitura após voltar permaneceu idêntica. O controlador preservou a instância do player e não buscou novas fontes nos blocos. As requisições observadas nas aberturas coincidiram com os corpos de mídia e os pedidos previstos da grade. Não se mediu tráfego externo de uma conta real.

### Hora contínua, fila e estresse

| Modo | Duração em ms | Interrupções | Descartes | CPU ms/s | PSS máximo KiB | Reserva mínima ms | Bytes do medidor |
|---|---:|---:|---:|---:|---:|---:|---:|
| A | 3.670.287 | 0 | 0 | 91,279 | 409.357 | 19.770 | 189.307.833 |
| B | 3.670.180 | 0 | 0 | 100,637 | 400.813 | 19.369 | 0 |
| C | 3.670.109 | 0 | 1 | 86,861 | 407.466 | 20.417 | 188.847.230 |
| D | 3.670.269 | 0 | 0 | 79,762 | 404.812 | 9.000 | 0 |

As horas rodaram em máquinas distintas, com HLS 180p. A soma exata inclui 1.381.430 B já presentes quando o observador de cargas começou, mais 187.926.403 B concluídos em A e 187.465.800 B em C. A última carga de A terminou após a última amostra periódica. A diferença de 460.603 B equivale a um segmento de 460.224 B e uma playlist de 379 B. A C19 histórica registrou 188.693.070 B em outra janela. Os resultados não sustentam inferência de economia de rede ou CPU entre esses executores.

Na C20 houve 124 transações de visita até a última leitura da hora ativa e zero na pausada. Cada bloco ativo registrou 12 transações e cada bloco pausado registrou zero. O atraso máximo do gravador foi 165 ms na hora, 219 ms nos blocos e 237 ms ao incluir o estresse. O conjunto do banco e auxiliares observado na hora tinha 61.440 B na C20 e 49.152 B na C19. A coluna `writes` é a versão lógica do medidor. `transactions` registra gravações de visita concluídas, sem contar as operações físicas do armazenamento.

[Dados de reprodução](C20/live.csv) · [Diferenças por bloco](C20/contrasts.csv)

Os 12 cenários de estresse por modo totalizaram 48 execuções. O vídeo de maior carga foi decodificado em 720p e terminou sem interrupções ou descartes. Houve adaptação em HLS e áudio separado. A lentidão sustentada injetada nos dois testes adaptativos causou interrupções de 3.123 a 3.479 ms nos quatro modos. Todos retomaram. Os demais cenários incluíram pressão de memória, atraso de cabeçalho, corpo interrompido e playlist congelada. Não houve ensaio físico de 4K.

### Aberturas, DNS e grade

[Cada abertura](C20/openings.csv) · [Medianas, p95 e máximos](C20/stats.csv) · [Contraprova](C20/contraprova/stats.csv)

Cada condição teve seis lotes com 10 aberturas frias, 10 aquecidas, 2 com grade e domínio compartilhado e 2 com domínios distintos. O p95 é o elemento no posto superior de 0,95 × n. Os números da tabela são mediana e p95 do primeiro quadro, em ms. O CSV inclui o pior valor e as mesmas estatísticas para início de reprodução, prontidão, relógio de áudio, DNS e chamadas da grade.

| Cenário | n por modo | A | B | C | D |
|---|---:|---:|---:|---:|---:|
| Fria | 60 | 245,5 / 481 | 250 / 507 | 234 / 492 | 240,5 / 521 |
| Aquecida | 60 | 200 / 275 | 200,5 / 278 | 198,5 / 306 | 202,5 / 268 |
| Grade compartilhada | 12 | 366 / 411 | 338 / 457 | 304 / 382 | 341 / 414 |
| Grade distinta | 12 | 484 / 630 | 406 / 571 | 421 / 576 | 442,5 / 584 |

Foram 576 aberturas sem interrupção. Em 288 ativas, chegaram 1.380.970 B por abertura, exatamente o esperado. Nas 288 pausadas o incremento foi zero. Houve duas playlists e três segmentos em cada execução. A grade adicionou oito capas e quatro catálogos, fora do consumo do título. A primeira resolução fria emitiu uma consulta A e uma AAAA. A aquecida não precisou de nova consulta de mídia. O teste usa um resolvedor controlado. As duas suítes JVM incluíram 50 casos CloudflareDns cada, com concorrência, falhas, recuperação e TTL/Age.

Os descartes nas aberturas foram 8, 15, 22 e 19 em A, B, C e D. Em C, 22 aberturas perderam um quadro cada, sobretudo a quente. A diferença em relação a A apareceu em cinco dos seis lotes. Repetimos o trabalho de aberturas no mesmo SHA, com os mesmos hashes de mídia e as mesmas ordens intercaladas, em outro executor. As duas instalações de cada versão compartilhavam os hashes de aplicativo e teste dentro de cada rodada. Os binários de depuração diferem entre executores.

A [repetição](C20/contraprova/openings.csv) registrou 2, 2, 0 e 0 descartes, também sem interrupções. As medianas a frio passaram a 183, 186, 183 e 184 ms. O deslocamento de todos os modos e a mudança de sinal dos descartes tornam inconclusiva a atribuição ao medidor. Não se descartou a primeira execução nem se usou a segunda para alegar melhoria. Nos dois ensaios juntos, 576 aberturas ativas coincidiram com os bytes enviados e as 576 pausadas tiveram incremento zero.

![Primeiro quadro e descartes](C20/aberturas.svg)

### TV ao vivo, filmes e séries

Nas [32 execuções de janela](C20/windows.csv) houve 12 atrasos dentro da janela, 12 perdas com código 1002 e 8 casos de fronteira. Os 16 resultados com 1002 registraram duas tentativas e uma recuperação rápida. Os outros 16 tiveram uma tentativa. Todas mantiveram a mesma instância e zero buscas de fontes. Em 30.106 a 30.173 ms de observação após retomar, avançaram 435 a 438 quadros e 1.409 a 1.415 buffers de áudio por ensaio. A tabela usa apenas os três pares centrais por condição. O tempo até retomar parte do início do estímulo, incluindo a espera intencional.

| Mediana em ms | A | B | C | D |
|---|---:|---:|---:|---:|
| Inatividade com atraso | 620 | 636 | 831 | 577 |
| Até retomar com atraso | 6.239 | 6.235 | 6.457 | 6.504 |
| Inatividade com 1002 | 2.562 | 2.499 | 2.360 | 2.551 |
| Até retomar com 1002 | 10.224 | 10.418 | 10.374 | 10.388 |

Nos [filmes e séries](C20/vod.csv), os 15 métodos por condição cobriram 406 transitório e persistente, troca de fonte, quatro toques de retrocesso e de esquerda, busca paralela, cache, resposta tardia e retomada. Ao recusar 7min42s, as posições preservadas de filme e série ficaram entre 691.023 e 691.066 ms até retomar. O maior atraso amostrado de passagem pela thread principal foi 99 ms. O teste de intervalos confirmou que a releitura local de 125.000 B não acrescentou bytes de rede. Os contadores dos ensaios reais incluem a preparação e o avanço do player. Não se atribuiu a diferença de volume entre execuções inteiras ao cache.

## Incidentes, repetições e reprodutibilidade

- [Primeiro laboratório](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49778338030) em `c8e05cabc98ff47f504ca85742745c09de05aa55`. O Gradle não localizou o POM do Gson 2.10.1 no executor de atualização. O caminho de repetição passou a usar o espelho do Maven Central também nesse caso, preservando a versão. As janelas Compose não herdaram o português na primeira montagem. A seleção do idioma do app no Android e o fornecimento explícito de recursos aos testes corrigiram as seis falhas de interface. A produção permaneceu igual.
- Na mesma rodada, `delayInsideWindow` de A atingiu 45 s e passou na repetição do par. `refillThenLoss` de C atingiu 40 s antes da segunda injeção. O último diagnóstico em ambos era READY, iniciado e sem erro. As esperas exigiam um fim de rebufferização após atrasar o corpo em 6 s. Uma reserva suficiente pode evitar a interrupção, mas o último estado não comprova a causa. Todos os 32 casos passaram na revisão final com os mesmos limites. O teste sem DNS usa o endereço numérico do servidor sintético para evitar depender do nome resolvido pelo emulador. Um evento local de resolução, sozinho, não comprova consulta externa adicional.
- Os [dados iniciais](C20/primeira/) contêm 271 execuções Android, 263 aprovações e 8 falhas. O [primeiro build](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49778345075) ficou mais de 75 minutos sem nova linha após o início da compilação Kotlin. Foi cancelado manualmente por já ter sido substituído. O novo build começou após o encerramento. A indisponibilidade temporária da API de artefatos foi resolvida por nova leitura.
- O [laboratório da candidata](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49783131627) aprovou a instalação, o painel, os blocos, a estabilidade, o estresse, as janelas e os filmes. Durante a primeira abertura de `c17MovieParallel` no controle A, o estado estava em buffering, posição 690.000 ms. A seleção completa passou em instalação limpa. Os resultados de filmes A no relatório usam `vod-retry-A`. Os CSVs mantêm a primeira tentativa.

### Comandos de reprodução

Execute a partir da raiz. O laboratório requer runner com KVM, Android TV API 36, Java, SDK e dependências do projeto. Os dois disparos abaixo representam o procedimento usado no SHA congelado. Repetir o disparo com uma ponta posterior gera outra revisão. O limite de cada trabalho da matriz foi 180 minutos.

```bash
./gradlew -PtclUnsignedRelease=true :app:compileFullDebugAndroidTestKotlin :app:testFullDebugUnitTest --tests '*C*PlaybackUsageTest'
./gradlew -PtclUnsignedRelease=true :app:testFullDebugUnitTest
gh workflow run pr-full-debug-build.yml --ref nuviotv-tv-p755 -f tcl_android_fixtures_only=true
gh workflow run pr-full-debug-build.yml --ref nuviotv-tv-p755 -f tcl_unsigned_release=true
gh run rerun --job 153375347172
python3 docs/optimization/tcl-p755/C20/auditar.py
```

Os filtros FullRelease estão no [workflow congelado](https://github.com/maurotrindade77/NuvioTV-Plus-/blob/602b5535c86d349650cb0c1c6253e39ff72ccf0b/.github/workflows/pr-full-debug-build.yml). As seleções Android e a leitura dos resultados estão nos scripts [de execução](../../../scripts/test-tcl-android-fixtures.sh), [do laboratório](../../../scripts/c17/lab.sh) e [da atualização](../../../scripts/c17/upgrade.sh).

## Distribuição

[Build](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49792492617) · [Emulador](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49783131627) · [Assinatura](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49838709246) · [Upload](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49838929763)

O build minificado passou pela conferência da configuração pública, login, TMDB, Matroska e identidade do aplicativo. O APK interno sem assinatura teve 72.375.566 B e SHA-256 `a6ae1f914bd46accb5106b1c3ab25931506467fa44a9506acd4aa2189ee0e719`. A tag da candidata aponta para o commit do aplicativo. A execução protegida usou a tag `tcl-signing-v3` em `f743d3c7edfecdf53a0faee33d4232cdd5189532` e o ambiente `tcl-p755-signing`. O registro documental posterior não altera a revisão incorporada.

O download público sem autenticação foi idêntico byte a byte ao único APK assinado. Foram verificados o recibo, o manifesto, o código, o pacote, a revisão em META-INF, a ausência de depuração e da permissão REQUEST_INSTALL_PACKAGES, a ABI, o alinhamento e o certificado com um signatário e assinaturas v2 e v3.

```bash
apk=NuvioTV-Plus-TCL-P755-Candidato-20.apk
sha256sum "$apk"
python3 scripts/verify_tcl_arm32.py "$apk"
aapt2 dump badging "$apk"
zipalign -c -P 16 4 "$apk"
apksigner verify --verbose --print-certs "$apk"
```

## Validação posterior na TCL P755

1. Instalar sobre a C19 e conferir login, preferências, Favoritos, Recentes e histórico. Registrar o consumo inicial.
2. Assistir ESPN pelo BestCine por 75–90 min, SporTV por até três horas e uma sessão pelo Fênixtv. Testar também filme 4K do TorBox com retrocesso.
3. Comparar a visita e o total antes e depois de reiniciar. Usar a pausa da coleta apenas em sessão controlada. Preservar os dados reais.
4. Se travar, observar a recuperação por cerca de 30 s e registrar os dois diagnósticos em Ampliado + Técnico e o consumo da visita antes de abrir outra fonte.

O laboratório não reproduziu a rede, a carga da operadora ou os decodificadores da TV física. Os dados não permitem concluir que a instabilidade da ESPN esteja resolvida.
