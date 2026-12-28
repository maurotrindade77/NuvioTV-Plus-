# NuvioTV Plus para TCL P755 · C44 · Frente A

**P755-C44-R01, revisão 2.** Alinhamento encerrado com a confirmação de B.
O proprietário autorizou o desenvolvimento e os testes de A. Esta etapa é local.
A versão publicada continua sendo a C43. A compilação local para testes
mantém sua identificação. A candidata depende da confirmação da entrega e
da pausa nos envios de B, da validação final e da autorização de distribuição.

| Referência | Identificador |
| --- | --- |
| Branch compartilhada | `nuviotv-tv-p755` |
| Base comum | `46eb13fa33c11e645ca27fd82fbd811ad430faa9` |
| Código publicado da C43 | `3831161c7576073fc2da7b031e07a04524e1e1ed` |
| Instalação a preservar | `1.2.0-beta.4-tcl-c43`, código 1128 |

A base contém a [documentação da C43](../RELATORIO-TCL-P755-C43.md) posterior
à publicação. A revisão 2 continua válida. Os três commits enviados por B
foram inspecionados na branch compartilhada. Os sete arquivos alterados
respeitam o mapa. A incorporou a ponta `c520dc9f22644dc779ddefa3b95828a8af1105d6`
no clone local sem reescrever nenhum commit publicado.

## O que mudou na reprodução ao vivo

### Retorno com verificação

A lista HLS pode receber novos segmentos e perder os primeiros em momentos
diferentes. A C43 exigia o mesmo número de segmentos nas duas listas. Agora
`HlsSceneAudit.Evidence.revalidate` admite crescimento ou redução apenas quando
o grupo inteiro e todo o sufixo anterior continuam idênticos. O início novo
precisa estar entre o início antigo e o primeiro elemento do grupo. Se houver
data de programa, ela deve avançar precisamente pelo tempo removido. A lista
precisa conservar o tipo de relógio e a duração alvo. São recusados recursos
reutilizados, corpos alterados, datas divergentes e qualquer grupo novo que
a prova anterior não permita descartar. A posição é recalculada na janela nova,
com nova conferência da reserva. A leitura normal ainda precisa comparar o
SHA-256 do conteúdo integral na ordem correta antes de liberar a posição.

### Retorno sem consulta prévia

Às vezes a posição inicial do Media3 cai dentro do primeiro segmento do grupo
correto. A C43 exigia que coincidisse exatamente com o início dele.
`HlsReverseOverlap` mantém o pedido inicial do Media3 e só admite observar
esse caso quando há um grupo único com data compatível, o ponto inicial
não ultrapassa a cena e sobra reserva no destino. O alvo parte do início
do grupo, evitando somar duas vezes o deslocamento interno. Após atualização
da lista, o grupo deve manter as mesmas identidades e a posição é recalculada.

Uma leitura incompleta encerrada interrompe a prova. A próxima decisão do
player libera a posição padrão sem aguardar o esgotamento do prazo. Falha,
cancelamento, mudança de janela incompatível ou expiração nunca autorizam
uma correção tardia. Uma busca explícita do usuário continua tendo prioridade.

| Proteção | Valor mantido |
| --- | --- |
| Prazo total do retorno natural | 2.200 ms, exclusivo |
| Até a primeira conclusão ou entre conclusões | 850 ms, exclusivo |
| Verificação opcional | 1.600 ms, sem prorrogação |
| Reserva temporal para aceitar a oferta | De 800 a 1.600 ms restantes, inclusive |
| Reserva ao fim da janela | Duas durações alvo do destino mais 1,5 s |

### Pular trecho repetido

Quando três segmentos curtos formam uma cena com contexto, o limite entre
dois blocos maiores pode cair em dois lugares. Na C43 era reconhecido o arranjo
`anterior + cena | seguinte`. A frente A também reconhece
`anterior | cena + seguinte`. O primeiro PTS escolhe uma divisão para testar.
O player exige os três conteúdos completos, identidades adjacentes e únicas,
relógios coerentes, janela atual e todos os corpos até a borda disponíveis.
Evidências das duas orientações não podem ser combinadas. A coleta usa os
bytes das leituras normais. O limite continua em seis leituras elegíveis e
60 s. A oferta ainda exige ganho mínimo de 2 s e nova verificação ao clicar.

Os eventos `REPEAT AVAILABLE` e `REPEAT USER` agora mostram `targetMs`,
`plannedMs` (distância da posição corrente até o alvo), `tailMs` (tempo na
janela após o alvo) e `elapsedMs` (tempo desde o início da observação da opção).
Cada amostra usa sua própria janela. A reserva na playlist difere da quantidade
já baixada. Para medir ganho percebido, conferir a cena exibida após o clique.

### Alcance da correção

No ensaio histórico o destino oferecia cerca de 2,9 s após a cena e exigia
31,5 s de reserva. Avançar o relógio em 42 s ou baixar a reserva global
poderia perder conteúdo ou causar nova interrupção. Mantivemos os limites.
A verificação pode conservar a origem saudável. A troca direta ou automática
sem trecho equivalente ainda pode recuar ou avançar. Permanecem em aberto as
medidas físicas relativas a −42,04 s, +36,37 s e +45,59 s observadas em
ensaios sintéticos da C43. A aprovação de uma posição em JVM não mede o
primeiro quadro, o áudio ou a continuidade efetiva na TV.

## Integração com B

A mantém HLS, diálogos, controladores, persistência, eventos de rede, scripts,
laboratório, versão e entrega. B mantém `VodSeekObservation.kt`,
`VodSupervision.kt`, `EpisodeOpening.kt`, `ProgressiveRangeCheck.kt`,
`PlaybackSourceRenewal.kt`, `AttemptSummary.kt` e `PlaybackAttemptHistory.kt`.
B reserva `C44VodPlaybackTest.kt`, `C44HttpPlaybackTest.kt` e
`C44VodSeekAndroidTest.kt`. A reserva `C44HlsPlaybackTest.kt`. Arquivos
adicionais ou contratos entre os ambientes exigem combinação prévia.
`PlaybackSourceContinuity.kt`, `PlaybackFallbackCalls.kt` e
`PlaybackRetryAfter.kt` permanecem referências de leitura.

### Posição de reabertura e progresso

Em um exercício local com os componentes da C43, um VOD de 900.000 ms saiu
de 120.000 ms em direção a 142.138 ms. Chamamos `observeVod` na descontinuidade
e simulamos a condição de substituição por um item de 8.000 ms. O quadro
abaixo compara os valores candidatos, sem executar a gravação em disco.

| Estado | Destino solicitado | Posição para reabertura por substituição | Posição elegível para persistência |
| --- | ---: | ---: | ---: |
| Busca pendente | 142.138 | 142.138 | 120.000 |
| READY | 142.138 | 142.138 | 142.138 |
| Em reprodução | 142.138 | 142.438 | 142.438 |
| PAUSED_READY | 142.138 | 142.138 | 142.138 |

O resultado explica por que A e B precisam medir separadamente o destino,
a posição usada pela recuperação e o progresso efetivamente gravado e lido
em Continuar assistindo. Outros caminhos de recuperação podem usar a posição
corrente. A C42 registrou 502 a 454 ms de USER SEEK e 436 ms de SEEK. A
primeira amostra PLAY veio 3.227 ms após SEEK. A diferença de 38.117 ms entre
142.138 e 180.255 ms continua sem confirmação visual ou nexo causal.

1. A confere o comando, a descontinuidade e a reprodução nos controladores
   principal e de inicialização. B valida a busca e escolhe a posição da
   recuperação. Preservar `READY`, `PAUSED_READY`, `vodSeek.awaiting()` e
   o isolamento entre players, episódios e perfis. Evitar exigir avanço
   do áudio em toda busca pausada.
2. No caminho de `OnSeekBy`, o agendamento em 700 ms pode ser cancelado
   por nova busca. Ensaiar 699, 700 e 701 ms, com busca pendente, preparada,
   em reprodução, pausada, substituída e com saída ou mudança de episódio.
   Conferir primeiro quadro, duração válida, gravação real e leitura após
   reabrir. O temporizador sozinho não comprova persistência.
3. Quando `flushPlaybackState` estiver ativo, conferir o salvamento via
   `flushPlaybackSnapshotForSwitchOrExit` antes de `vodSeek.clear()`.
   Manter as duas regressões de `C17PlaybackSeekTest` no XML de cada suíte.

### HTTP e identificação da busca

O exercício local sobre a C43 chamou `range` com um erro 502 e depois um 206 válido.
O detalhe do sucesso ficou ausente. Com nova busca entre as respostas, um
206 tardio do intervalo antigo ocupou o primeiro registro e o intervalo da
nova busca ficou ausente. É uma limitação do histórico detalhado. O ensaio
não demonstra falha na transferência, confirmação da busca ou perda de cena.

Com o contrato de B, a criação da chamada associa a tentativa da geração
vigente e o comando de origem. A conecta `scopedTo` e
`responseHeadersEnd`. B trata `requestSeek`, `range`, `seekResult`,
`AttemptAccumulator.result` e a validação progressiva. Uma origem incerta
deve continuar indeterminada e nunca confirmar a busca atual. A chamada
alternativa HTTP/2 de 403 herda o `TraceBinding` original. Separar esse fluxo
do 502. Distinguir resposta em cabeçalhos, 200 integral, 206 validado,
início de corpo e progresso real. Registrar tempo monotônico em ms, posições
em ms e intervalos numéricos em bytes. Proibir URLs, cabeçalhos brutos e
credenciais nos registros.

Repetir erro da busca 1, início da busca 2 e 206 tardio da busca 1. Preservar o
primeiro intervalo válido da segunda busca. Cobrir ainda 206 inválido, 200,
redirecionamento, cancelamento, saída, troca de perfil e limpeza. Sem consultas
adicionais. Conservar três tentativas por perfil, 40 eventos por tentativa,
quatro buscas no resumo e 15 min após fechamento. Combinar mudanças em
`AttemptEvent` com o mapeamento exaustivo de `PlaybackAttemptTraceDialog`.

Manter separada a observação de 49,161 s entre OPEN e EXIT do manifesto na
rodada da C36, cuja versão não aparece na captura. Medir requisições reais,
tentativas internas, reaberturas, reserva, espera pedida pelo servidor e
retomada estável. Preservar a mesma fonte primeiro, prazos, Retry-After e
proteções dos add-ons. Não alterar as partes ao vivo de `commandSeek` e
`recordLiveSeekIntent` durante a integração VOD.

## Próximas etapas

- B informa a base, o SHA completo da entrega, estado local ou enviado,
  arquivos, testes, falhas, pendências e confirmação da pausa nos envios.
  Integrar cada mudança uma única vez. Se a ponta mudar, revisar o delta e
  repetir as verificações afetadas. Evitar reescrever histórico compartilhado.
- A valida a combinação exata. O seletor de testes inclui C44 e exige os dois
  métodos da C17. A lista obrigatória inclui as três classes JVM da C44.
  O teste Android foi selecionado explicitamente. Conferir novamente os
  XML de FullDebug, FullRelease e Android na candidata. Comparar classes, métodos,
  ocorrências, falhas e ignorados com a base. Conferir runs antes de disparos.
- No laboratório Android, alternar a ordem C43 e C44 com a mesma mídia. Separar
  tempo até a primeira imagem, áudio, avanço conjunto e posição real. Registrar
  pares, medianas, diferenças pareadas e casos individuais, inclusive ba-proof
  e ba-clock. Reavaliar os 780 ms, 95 ms e o histórico de 287 ms.
- Validar atualização sobre a C43, seis migrações com reinício, BLOCK, ASK e
  ALLOW com DNS ligado e desligado, perfis, progresso, ANR, falhas nativas,
  as 28 bibliotecas ARM e o certificado anterior. Confirmar o código disponível
  antes de preparar versão. Distribuição depende da autorização correspondente.
- Na TCL P755, guardar os registros antigos e limpar apenas os diagnósticos.
  Usar ESPN e SporTV do BestCine, com alguns minutos na fonte inicial, em
  01 → 03 → 01 e 03 → 01 → 03. Separar verificação, troca direta, recusa e
  recuperação automática. Registrar relógio de jogo, primeira imagem, áudio,
  estabilização, foco e disponibilidade do salto no primeiro minuto, clique,
  repetição anterior e restante. Incluir sessões longas, VOD e próximo episódio.
- Preservar por perfil o buffer 15/45/5/3 s, histórico 0 s, memória nativa,
  gestão automática com alvo indicado de 200 MB, sem expansão, cache VOD em
  disco e rede paralela desligados, DNS Cloudflare, seleção de fontes,
  limpeza de diagnósticos e Continuar assistindo. Estes são os valores da
  televisão do proprietário. Não impor preferências globais.

## Evidências locais de A

### Reprodução do defeito e da correção

O primeiro grupo de testes isolados executou 32 métodos anteriores e seis
novos sobre o código da C43. Falharam quatro casos novos. A janela íntegra
com contagem diferente foi rejeitada, o padrão dentro do primeiro segmento
ficou sem admissão, uma leitura truncada continuou aguardando e a segunda
orientação da fronteira ficou sem alvo. Após a correção, passaram os 38.
A seleção final isolada passou em 42 de 42, incluindo os dois casos C17
e dez C44. Os casos adicionais cobrem bordas de tempo, leitura excedente,
resposta tardia e os dados de oferta e clique.

Os quatro CSV do ensaio original da C43 coincidiram byte a byte. Cada linha
da tabela tem seu próprio denominador. Uma captura pode originar vários
controles de retorno.

| Ensaio | Resultado com o bloco A |
| --- | --- |
| C40 e C41 | 120 relógios PTS conferidos, 260 e 528 casos preservados |
| Capturas C43 | 140 registros idênticos |
| Retornos C43 | 22 imediatos, 22 após deslocamento, 66 recusas corretas |
| Cadência C43 | 80 confirmações e 432 recusas em 512 combinações |
| Cena no fim do primeiro bloco | 24 alvos, 168 recusas, ganho calculado de 19.142 a 20.575 ms |
| Cena no início do segundo bloco | 0 de 24 na C43, 24 de 24 na C44 A, 192 recusas em ambas |
| HTTPS local, rodada final | 15 confirmações exatas e 33 recusas em 48 execuções |
| Controles Python | 11 testes de reinício e seis controles históricos de continuidade |

Na nova orientação, oito grupos de cinco segmentos foram avaliados com
deslocamentos de 100, 500 e 2.400 ms. A cena ainda não estava disponível
na primeira janela. As duas atualizações seguintes não ofereciam margem.
Aos 32 s do relógio simulado, após a terceira atualização, os alvos ficaram
13.145 a 15.445 ms à frente da posição corrente. Sobraram 42.645 a 44.945 ms
até a borda da janela. Os tempos de publicação são hipóteses sintéticas.
Os 192 controles incluem dano no anterior, na cena e no seguinte, ausência,
truncamento, expiração, modo automático e recarga. Não foi testada a renderização.

Na rodada final de HTTPS local houve 16 recusas de variante ou rota,
quatro por mutabilidade, quatro por diferença de conteúdo e nove por
tempo. Uma das nove foi uma abertura fria elegível que consumiu 1.189 ms
da verificação. Os 411 ms restantes ficaram abaixo dos 800 ms exigidos.
Na primeira rodada essa abertura expirou. Os 15 alvos confirmados em cada
rodada coincidiram com os esperados. A variação de tempo no computador
compartilhado impede estimar latência da TV a partir desse ensaio.

### Como repetir

Usar JDK 17, o kit sintético com os 120 arquivos em `Midia` e a lista de
hashes da C41, como no [laboratório da C43](../C43/validacao/README.md).
A partir da árvore com o código de A, definir `repo43` para a base comum,
`repo44` para a revisão de A e `kit` para o diretório pai de `Midia`.
Os scripts existentes aceitam dependências em `JARS` e `MEDIA3_DECODER_AAR`.

```bash
set -e
d=docs/optimization/tcl-p755
out=$(mktemp -d)
mkdir "$out/anterior"
bash "$d/C43/validacao/local/comparar.sh" "$repo44" "$kit" "$out/anterior" 43
for f in capturas43 voltas43 fronteira cadencia; do
    cmp "$d/C43/validacao/local/$f.csv" "$out/anterior/$f.csv"
done
bash "$d/C44/validacao/local/comparar.sh" "$repo43" "$kit" "$out/base" 43
bash "$d/C44/validacao/local/comparar.sh" "$repo44" "$kit" "$out/novo" 44
cmp "$d/C44/validacao/local/direita43.csv" "$out/base/direita43.csv"
cmp "$d/C44/validacao/local/direita44.csv" "$out/novo/direita44.csv"
bash "$d/C42/validacao/local/executar.sh" "$repo44" "$kit" --tls
python3 -B scripts/c17/test_restart.py
python3 -B "$d/C28/lab/continuidade.py"
./gradlew -PtclUnsignedRelease=true :app:testFullDebugUnitTest
```

O seletor 43 do laboratório original escolhe as rotinas a executar.
A árvore passada como primeiro argumento determina o código compilado.
Os arquivos [direita43.csv](validacao/local/direita43.csv) e
[direita44.csv](validacao/local/direita44.csv) permitem conferir o mesmo
caso nas duas versões. [https44.csv](validacao/local/https44.csv) contém
a rodada final com servidor local. Os tempos de rede variam entre execuções.

### Provas complementares do primeiro bloco

Em uma cópia do ensaio de cadência da C43, desloquei a posição padrão
de 9.009.000 para 9.759.000 µs, dentro do primeiro segmento. As 80
confirmações conservaram os alvos e as 432 recusas respeitaram a nova
posição padrão. As decisões positivas ocorreram de 611 a 2.199 ms
(mediana 1.405,5 ms em relógio simulado). O teste mede a regra de
admissão. Não estima a demora na tela.

Um ensaio com tempo virtual executou o agendamento real de
`scheduleProgressSyncAfterSeek` e interceptou a entrada de
`saveWatchProgressInternal`. Aos 699 ms ainda não havia chamada. Aos 700 ms
foram encaminhados 120.000 ms para uma busca pendente, 142.138 ms em READY
ou PAUSED_READY e 142.438 ms em reprodução. Sem primeiro quadro e ao vivo
não houve envio. Uma nova busca aos 699 ms adiou o envio até 1.399 ms. Os
sete cenários passaram. O armazenamento e o servidor não foram exercitados.

Ao simular separadamente uma troca aos 699 ms, o salvamento explícito usou
o ponto confirmado, mas a tarefa antiga ainda estava ativa depois de
`flushPlaybackSnapshotForSwitchOrExit`. A troca de episódio pode parar
o player antes de liberá-lo. O próprio primeiro quadro já evita uma gravação
prematura durante a preparação. O temporizador também dispara notificações
de integração. A correção encerra o agendamento no momento da troca,
preservando o salvamento explícito antes de limpar a observação.

### Suíte FullDebug com A sobre a base comum

O Gradle local passou em 4.271 testes, com um ignorado por dependência de
mídia externa e nenhuma falha. A primeira compilação foi interrompida com
a desconexão do ambiente. A retomada terminou com sucesso em 9 min 15 s.
Conferi o SHA-256 do XML publicado da C43 e comparei classe, método,
resultado e quantidade de ocorrências. Permaneceram as 4.262 ocorrências
originais da C43, inclusive o único ignorado. Foram acrescentados dez testes
HLS. O verificador do workflow aplicado localmente aos XML FullDebug recusou
a retirada, omissão de execução e falha simulada de métodos C17 e C44.

## Integração local com os módulos recebidos

A sequência no remoto começa com a observação VOD de B em `16bdb8bc5`,
a associação HTTP em `22fc3a8d5` e a prova Android em `c520dc9f2`.
A reaplicou apenas o próprio commit local de HLS sobre essa base. Nenhum
arquivo de B foi editado por A. A conferência local não substitui a confirmação
de pausa de B nem a validação da candidata em uma revisão fixa.

### Associação de chamadas

`TraceBinding` guarda o objeto do comando quando o OkHttp cria a chamada.
A opção HTTP/2 já propagava o vínculo original. O observador de cabeçalhos
e o validador progressivo recebem agora a mesma identidade, inclusive no
cliente de intervalos paralelos. Nenhum dos dois escolhe o comando que
estiver ativo na chegada de uma resposta antiga. Uma chamada sem vínculo
continua indeterminada. A mudança não liga rede paralela nem faz novas
requisições. Cabeçalhos de chamadas já canceladas não alimentam o detalhe
de recuperação de intervalos.

Um teste em servidor local abriu duas buscas com erro 502. O 206 atrasado
da primeira e o 206 da chamada filha mantiveram a identidade anterior.
A primeira resposta válida da busca 2 ficou disponível somente na quinta
e última requisição, sem produzir READY. O teste exercita a propagação
do vínculo com a função de fallback real. Não negocia HTTP/2 com um
servidor externo nem atribui o caminho de 403 ao erro 502.

O diálogo de tentativas recupera do resumo as primeiras amostras retida,
preparada e de intervalo válido após falha quando a linha original saiu da
janela de 40 eventos. Exibe apenas dados técnicos relativos à busca e evita
duplicar eventos ainda presentes. Não houve ampliação das retenções, alteração
de esquema ou criação de valor novo em `AttemptEvent`.

### Progresso, troca de episódio e reabertura

O teste de saída no controlador usa tempo virtual e uma gravação interceptada.
Aos 699 ms o salvamento explícito encerra a tarefa antiga. Aos 700 e 701 ms,
com o temporizador já executado, o salvamento explícito permanece válido.
Não se deduz que houve uma única escrita nesses dois casos. O teste preserva
o aviso de encerramento e impede um reinício de acompanhamento atrasado.

O ensaio adicional [Disco.kt](validacao/local/Disco.kt) usou o controlador
de progresso, a montagem de `WatchProgress`, `WatchProgressPreferences` e
DataStore em arquivos temporários. O player, o encaminhamento de repositório,
o perfil e as integrações externas foram simulados. Após cada saída, o teste
fechou o escopo do DataStore e abriu outra instância sobre os mesmos arquivos.
Usou um episódio sintético distinto por cenário. A consulta foi
`getEpisodeProgress` com perfil e episódio explícitos.

| Recuo de 152.288 para 142.138 ms | Posição lida aos 699, 700 e 701 ms |
| --- | ---: |
| Busca ainda pendente | 152.288 ms |
| READY válido | 142.138 ms |
| Reprodução com progresso | 142.438 ms |
| PAUSED_READY válido | 142.138 ms |
| Primeiro READY incompatível em 180.255 ms | 152.288 ms |
| READY válido seguido de amostra incompatível | 142.138 ms |

Em cada um dos 18 casos o próximo episódio e o outro perfil continuaram
sem progresso. Não houve sincronização de nuvem, reinstalação, uso de conta
real ou verificação visual da fileira Continuar assistindo. O ensaio é uma
verificação auxiliar fora das suítes Gradle. Para repetir, compilar o arquivo
com Kotlin JVM 2.3, JDK 17, módulo `app_fullDebug`, dependências do teste
unitário FullDebug e o JAR da aplicação como amigo (`-Xfriend-paths`).
Executar `com.nuvio.tv.ui.screens.player.DiscoKt` com o mesmo classpath.
Os arquivos temporários são eliminados no final.

### Laboratório Android preparado

A suíte principal seleciona `C44VodSeekAndroidTest` e o ensaio `range`
repete a classe nas duas instalações após os seis ensaios originais.
O controle de `range` usa o código 1128 e o commit publicado da C43.
A cópia do teste para esse controle afeta apenas a instrumentação. Ambas
as instalações usam a mesma mídia `c17-vod.mp4` e medição ligada. A seleção
histórica de temporização continua separada. As mensagens de `C44Vod` entram
no registro do laboratório. Os métodos exigidos são `directRangeAndResume`
e `transient502AndResume`. Com XML sintético, o verificador aceitou os dois
métodos e rejeitou ausência, duplicação, teste ignorado, erro e falha.
O ensaio de XML não comprova execução Android.

A preparação posterior da candidata deve atualizar em conjunto as outras
referências de controle, migração e versão. Até lá, não executar a matriz
de publicação ou interpretar os códigos atuais como uma nova versão instalada.

### Contador de buscas e posição de recuperação

Seis comandos VOD com descontinuidade, retenção, READY e avanço geraram
30 eventos SEEK. O resumo reteve os quatro comandos mais recentes. Na
primeira integração, o log contava os eventos como se fossem 30 buscas.
Agora, quando o resumo contém comandos, o log usa o último número
cumulativo. O teste exige seis buscas e quatro registros no resumo.
Sem comandos, continua valendo a contagem anterior, inclusive para o
evento ao vivo exercitado no teste.

O controlador registra no log VOD as descontinuidades do player vigente
com motivo numérico, origem, destino e duração do buffer em ms. Apenas
o motivo SEEK dispara os efeitos anteriores de uma busca. A prévia da
barra de tempo e uma posição ainda pendente ou retida deixam de substituir
a referência de recuperação durante a atualização periódica.

Em ensaio sintético de recuo PREVIOUS_SYNC, o ponto anterior era 152.288 ms
e o destino informado pela descontinuidade era 142.138 ms. O valor de
180.255 ms chegou após 3.227 ms e foi retido por B. Antes do ajuste de A,
esse valor ainda substituía a referência para recuperar um arquivo que
passasse de 900.000 a 8.000 ms de duração. Agora a referência permanece
em 142.138 ms e o progresso confirmado em 152.288 ms. Após READY válido
e avanço, a referência acompanha os 142.438 ms reproduzidos. O teste cobre
as decisões do controlador com relógio e player simulados.

Há um caminho distinto a conferir com B. Em
`PlayerRuntimeControllerInitialization.kt`, a falha de rede recebe
`currentPosition` do player. Para um VOD que continua com duração normal,
`handleNetworkPlaybackFailure` em `PlaybackSourceRenewal.kt` pode passar
`position` diretamente a `RenewalResume`. A proteção da referência
`vodPositionMs` não abrange esse caso. B deve conferir o ponto recebido
pela reabertura antes e depois de READY, inclusive sob falha 502 persistente,
pausa, comando substituído e mudança de episódio. Medir a posição de
reabertura, a cena exibida e o progresso salvo de forma independente.
O arquivo de B permanece intacto. Nenhum desses ensaios permite atribuir
o desvio físico da C42 ao 502.

### Falha intermitente na suíte de preferências

A primeira execução integrada local concluiu 4.288 casos, com 4.286
aprovações, uma falha e um ignorado. Os 26 casos novos passaram. A
comparação com o XML da C43 detectou a perda de uma aprovação em
`StreamLinkCacheDataStoreTest`. O teste usa apenas os arquivos numerados
de cache. A pilha indicou uma gravação de `player_settings_p2.preferences_pb.tmp`
pela migração do perfil 2 em uma pasta temporária já removida.

- O teste de cache passou isolado. Em 20 repetições do par com
  `ProfileDiagnosticsResetTest` no mesmo processo, ocorreram três falhas.
- Extraí da tag C43 os dois testes e as classes `PlayerSettingsDataStore`,
  `ProfileDataStoreFactory` e `StreamLinkCacheDataStore`. Os cinco arquivos
  coincidem com a árvore de trabalho. Recompilei apenas esses arquivos
  com as dependências locais. Em 20 repetições do par houve duas falhas
  com a mesma gravação. A evidência aponta para o encerramento do teste
  anterior, sem comprovar defeito de cache em uso normal na TV.
- Numa cópia externa, aguardar uma chave de migração gerou sete expirações
  em 40 pares. Descartei a solução. Em outra cópia, encerrar e aguardar
  a tarefa de preferências no fim do teste com `cancelAndJoin` eliminou
  a ocorrência nas 40 repetições, 80 testes aprovados. O ensaio acessou
  o escopo privado por reflexão apenas para investigar o ciclo de vida.
  Recomenda-se tornar explícita a propriedade do escopo no teste se o mapa
  de edição for ampliado. Não incorporar reflexão na aplicação.

Essas duas cópias ficaram fora do projeto. A suíte oficial continua com
os testes originais, os critérios de aprovação e a mesma dependência externa
ignorada pela C43. As repetições auxiliares ficam fora do total do Gradle.

### Verificações complementares de integração

Uma execução auxiliar reutilizou classes de teste compiladas antes das
mudanças de assinatura de B. Dez chamadas falharam com `NoSuchMethodError`.
Após recompilar os consumidores com as assinaturas atuais, passaram os
170 testes da seleção, incluindo os 28 da C44. A medição oficial é a
da suíte Gradle compilada a partir das fontes em conjunto.

No ensaio de seleção do laboratório, a sequência das seis medições de
intervalos HTTP permaneceu A, C, C, A, A, C, seguida pelas duas execuções
dedicadas A e C. Nessa sequência A identifica o controle da C43 e C o
candidato. Essas letras são distintas dos nomes dos ambientes de trabalho.
O ensaio simula a seleção e a ordem, sem inferir resultados de reprodução.

O ensaio [Cancelamento.kt](validacao/local/Cancelamento.kt) adicionou
cancelamento depois da chegada dos cabeçalhos em servidor OkHttp local.
Foram seis requisições, incluindo o redirecionamento. Depois do 502
da segunda busca, um 206 de intervalo inválido da busca antiga foi
rejeitado. Uma chamada criada antes dos dois comandos ficou sem atribuição
e uma resposta cancelada após os cabeçalhos deixou a recuperação em aberto.
Somente o 206 validado após o 302 foi registrado para o comando 2. O estado
READY e o resultado da reprodução continuaram ausentes. O teste pode ser
repetido como Disco.kt, com a classe principal `CancelamentoKt` e MockWebServer.

## Resultado local da frente A após a integração provisória

A ponta remota conferida após os testes continuou em
`c520dc9f22644dc779ddefa3b95828a8af1105d6`. A execução final local de
`:app:testFullDebugUnitTest` e `:app:compileFullDebugAndroidTestKotlin`
terminou com sucesso em 19 min 1 s. O Gradle usou dependências em cache
e JDK 17. Os dois ensaios auxiliares, Disco e Cancelamento, também passaram
com o JAR gerado na última compilação. As 18 leituras de posição coincidiram
com as rodadas anteriores.

| FullDebug JVM | Aprovados | Ignorados | Falhas ou erros |
| --- | ---: | ---: | ---: |
| Referência C43 | 4.261 | 1 | 0 |
| C44 A com os três commits de B, rodada final | 4.289 | 1 | 0 |

A comparação com o XML de referência da C43, após verificar seu SHA-256,
preservou todas as 4.262 ocorrências originais por classe, método e estado.
A única dependência externa ignorada permanece em `FrameRateUtilsAfrTest`.
O teste de cache e o de limpeza passaram. A possibilidade de falha
intermitente no encerramento desses testes permanece documentada acima.

Os 28 acréscimos aprovados incluem 14 métodos de `C44HlsPlaybackTest`,
sete de `C44VodPlaybackTest` e sete de `C44HttpPlaybackTest`. Os métodos
`rapidRejectedTargetsRetainOnlyLastReadyPosition` e
`pausedSeekCanCommitAndOldPlayerCannotConfirmAnotherEpisode` da C17
passaram. Em cópias dos XML, o verificador local do workflow recusou cada
uma das 12 alterações simuladas, com método ausente, ignorado ou em falha
nas quatro classes. Nenhum teste novo foi dispensado.

O compilador gerou `C44VodSeekAndroidTest.class`. A execução instrumentada
requer aparelho ou emulador. Não havia dispositivo Android ou KVM disponível
para esta etapa. Permanecem pendentes o laboratório Android, a suíte de
release, as medidas físicas de continuidade e os controles de distribuição.
O resultado local permite avançar para a conferência da entrega de B.
Não houve alteração da identidade da C43, envio remoto por A, disparo de
GitHub Actions, assinatura ou publicação de APK.
