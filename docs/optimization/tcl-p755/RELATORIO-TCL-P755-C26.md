# NuvioTV Plus · TCL P755 · Candidato 26

[APK FullRelease ARM32 verificado](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-26/NuvioTV-Plus-TCL-P755-Candidato-26.apk) · [Pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-releases/tag/tcl-p755-candidato-26) · [Alterações desde a C25](https://github.com/maurotrindade77/NuvioTV-Plus-compare/tcl-p755-candidato-25...tcl-p755-candidato-26)

**A C26 recuperou o segmento após dois 404 em três situações com disponibilidade posterior confirmada.** Na C25 houve um erro fatal em cada uma delas. Na C26 não houve erro fatal nesses três cenários. Quando os segmentos permaneceram indisponíveis, continuaram ocorrendo interrupções nas duas versões.

Na troca de fonte ao vivo, o relógio da C26 marcou o alvo na primeira leitura das cinco trocas em que foi possível comprovar a correspondência. A imagem amostrada com reprodução ativa ficou entre 122 e 365 ms à frente. Uma imagem antiga ainda apareceu na preparação de uma dessas trocas. Sem correspondência segura junto à borda, a transmissão repetiu cerca de 42 segundos em ambas as versões. Não é possível garantir uma troca sem nenhuma perda ou repetição para todas as fontes.

A edição é destinada a testes na TCL P755. Não houve acesso físico a uma TV com a C26 nem aos segmentos do provedor do usuário. Os números se referem a mídia sintética identificável. Um 404 informa que uma requisição não obteve o objeto naquele endpoint. Sozinho não permite atribuir a origem do problema ao publicador, ao distribuidor, à validade da rota ou à rede.

## Comparativo na revisão de distribuição

[Execução 50712768343](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50712768343) · 14 cenários por versão, com 12 trocas no conjunto. A revisão da C26 testada em FullDebug é a mesma usada para o APK FullRelease. Os ensaios comparam dois ambientes emulados. Não há amostra suficiente para calcular uma taxa de falha em produção.

### Recuperação de mídia

| Cenário | Fatais C25 / C26 | Maior intervalo sem avanço conjunto C25 / C26 | Resultado da C26 |
|---|---:|---:|---|
| Ao vivo, publicação tardia | 1 / 0 | 2,955 s / 0,308 s | Trecho 70 recebido em 6,184 s de reparo |
| Troca e segundo 404 lento | 1 / 0 | 2,611 s / 1,247 s | Trecho 75 recebido em 12,721 s de reparo |
| Filme com prazo do servidor | 1 / 0 | 5,914 s / 0,294 s | Trecho 20 recebido em 2,205 s de reparo |
| Ausência permanente por 96 s | 3 / 3 | 24,390 s / 24,360 s | 13 requisições de mídia por versão |
| Falhas isoladas em canal | 0 / 0 | 0,376 s / 0,279 s | Duas recuperações |
| Falha isolada em filme | 0 / 0 | 0,464 s / 0,174 s | Recebimento confirmado |
| Falha isolada em série | 0 / 0 | 0,341 s / 0,262 s | Recebimento confirmado |

O tempo de reparo começa após o primeiro 404. O trecho 70 recebeu o novo GET 5.023 ms após o segundo 404, 16 ms depois do avanço da lista. A reserva amostrada era de 8.419 ms. Na troca, o segundo 404 do trecho 75 demorou 9.855 ms no servidor. Na renovação da lista ainda havia 17.025 ms de reserva medida. No filme o novo GET ocorreu 1.030 ms após o prazo de um segundo ter sido comunicado. Os três casos terminaram sem reabertura adicional. Na troca há uma mudança de tentativa correspondente ao comando do teste. Houve também um erro não fatal de carga sem status HTTP na troca, antes da injeção dos 404. Não o atribuo ao reparo.

No fim do caso ao vivo, houve outros dois 404 do trecho 90 e a observação terminou durante a espera. No caso combinado, a resposta do trecho 95 só foi registrada no servidor após a janela de medição. Não conto esses dois trechos como recuperados. No controle de pausa durante a espera e na pausa após falha isolada não houve erro fatal nem mudança de tentativa. Os limites de cancelamento também foram testados diretamente com o leitor.

### Cena de destino

A tabela usa o instante capturado pelo player como referência. A posição é o primeiro valor de relógio observado na nova janela, corrigido pelo início real da janela. A imagem ativa é a primeira amostra de vídeo válida no primeiro registro de reprodução ativa do destino ou depois dele. Valores positivos indicam que a amostra já passou do alvo. Essa diferença inclui o tempo até a coleta. Não mede diretamente a duração de uma cena perdida.

| Troca | Imagem ativa C25 | Imagem ativa C26 | Erro do relógio inicial C26 | Posição do conteúdo após cerca de 5 s na C26 |
|---|---:|---:|---:|---:|
| Segmento comum | +875 ms | +179 ms | 0 ms | +3.724 ms |
| Bloco reagrupado completo | −5.611 ms | +218 ms | 0 ms | +3.764 ms |
| Bloco sem o primeiro trecho na origem | −5.852 ms | +122 ms | 0 ms | +3.751 ms |
| Atraso manual | −5.480 ms | +365 ms | 0 ms | +3.994 ms |
| Atraso manual e resposta lenta | −6.005 ms | +239 ms | 0 ms | +4.035 ms |
| Sem prova perto da borda | −41.925 ms | −41.610 ms | −41.690 ms | −37.939 ms |

A primeira imagem durante a preparação do bloco parcial ainda ficou 7.010 ms atrás da posição de captura. Ela foi lida a 1.107 ms do comando. A primeira amostra com reprodução ativa ocorreu a 1.431 ms e já estava 122 ms à frente da referência. Nas cinco trocas com correspondência comprovada, o primeiro registro ativo ocorreu entre 1,247 e 1,473 s após o comando. A troca ainda leva tempo, mesmo quando o relógio está certo.

Nas 21 instâncias com reprodução ativa da C26 e nas 24 da C25, as amostras registraram 1920×1080 a 1,0× e avanço dos dois contadores. A soma das diferenças dos contadores de descarte por instância foi de 25 na C26 e 174 no controle. Os runners, o número de reaberturas e o agendamento das tarefas diferem. Essa comparação não comprova economia de CPU nem melhoria de decodificação na TV.

[Cenários](C26/validacao/data/repair/cenarios.csv) · [posições e imagens](C26/validacao/data/repair/correspondencia.csv) · [trocas](C26/validacao/data/repair/cenas.csv) · [respostas HTTP](C26/validacao/data/repair/segmentos.csv) · [contadores](C26/validacao/data/repair/reproducao.csv) · [eventos](C26/validacao/data/repair/eventos.csv)

## Implementação no player da TV

A base é a [C25 distribuída](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/15b5a2ed375a53c57e42431166d5c1747e0976ef), versão 1110. Na revisão [afc8795d1](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/afc8795d194c8cdeaa3dc31ee0284237a2ab85f2), a versão Full da TV passou a 1111. O aplicativo mantém o motor, a política de qualidade, a velocidade, as trilhas e os parâmetros gerais de buffer da C25. O trabalho foi feito no repositório da TV. Nenhuma mudança foi aplicada ao projeto Mobile.

### Após dois 404

[HlsSegmentRepair](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsSegmentRepair.kt) e [HlsRepairDataSource](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsRepairDataSource.kt) mantêm a recuperação dentro da mesma abertura HTTP do Media3. A carga original continua com a política da C25, incluindo a espera inicial de 750 ms quando elegível. Na C26, se a segunda resposta também for 404, o player pode fazer **uma última consulta ao mesmo objeto antes de entregar bytes ao extrator**.

- O pedido é GET direto e integral, para segmento publicado, único, sem criptografia, em uma única variante, sem mapa de inicialização, partes ou faixas externas no manifesto. As duas respostas precisam indicar `no-store` e não conter `Age`. Um `Retry-After` na primeira resposta continua fora desse reparo.
- No canal ao vivo, o atualizador de playlists já existente pode sinalizar avanço. A URL resolvida, sequência, época de descontinuidade, duração, instante do segmento e duração-alvo têm de continuar compatíveis. O sinal pode chegar durante a resposta lenta. A espera por atualização após o segundo 404 tem limite de 8 s e pode terminar antes, conforme a reserva.
- Se o segundo 404 indicar um único `Retry-After` entre 1 e 8 segundos, o player respeita o prazo se couber na reserva. Esta é a única opção adicional para uma lista encerrada de filme ou série. Sem instrução aplicável ou avanço relevante, não há terceira consulta.
- O limite absoluto usa a menor reserva medida, a velocidade, a validade da lista e uma margem de 1,5 s. Para uma resposta lenta ao vivo, a segunda chamada pode receber prazo adicional limitado por uma duração-alvo, 11 s e o tempo ainda disponível. A nova margem precisa comportar pelo menos 3 s ou duas transferências estimadas, o que for maior. Esse ajuste não aumenta a quantidade de mídia solicitada por segmento.
- A checagem usa o estado do player na thread de aplicação. Pausa, busca, troca de fonte e invalidação de geração interrompem a operação. A origem recebe no máximo três GETs diretos **nessa carga elegível**. Repreparação posterior pelo Media3 ou recuperação de sessão pode originar outras cargas. Nenhum endereço alternativo ou transcodificação foi introduzido.

### Troca de fontes ao vivo

[HlsSourceHandoff](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsSourceHandoff.kt) pode antecipar a busca quando os manifestos têm um segmento único e um vizinho compatível. A nova verificação de [HlsLiveOverlap](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsLiveOverlap.kt) também reconhece conteúdo idêntico agrupado de outra forma depois de uma busca ao vivo. O teste usa o próprio leitor do player, sem segunda reprodução ou cópia integral em memória.

1. Após a busca, o leitor mantém em memória até 24 resumos SHA-256 de segmentos TS completos de até 2 MiB, mais os metadados de identificação. Os resumos não são gravados no histórico do usuário. Esses limites restringem o reconhecimento. A reprodução de arquivos maiores continua normalmente.
2. Ao mudar para uma janela mais longa, a comparação usa a duração, os tamanhos e a ordem das partes, com o trecho atual entre vizinhos. Uma divisão elegível pode reunir até oito trechos, com até 16 MiB no total. Se faltar somente a primeira parte, o player pode verificar pelo fim do bloco pelo menos três partes completas de duração uniforme, com o ponto desejado dentro da área verificada.
3. O leitor calcula os resumos do destino durante o download normal. Uma diferença em qualquer parte comparada veta esse mapeamento. Para o novo caminho, a reserva publicada após o ponto precisa cobrir pelo menos duas durações-alvo e 1,5 s. É preciso haver ainda 3 s até o fim do bloco comparado. Essa verificação de disponibilidade publicada não garante que todo o material já está em memória.
4. Se a identificação chegar a tempo, o controlador aplica uma única busca durante a preparação e consome a posição pendente. Se faltar evidência, a política de retomada da C25 continua disponível. Não foi ativado o alinhamento forçado perto da borda que falhou na [investigação inicial](INVESTIGACAO-TCL-P755-C26.md).

A posição usada é a do relógio de reprodução. Em Android TV, a imagem amostrada pode preceder o comando ou a busca pode demorar a produzir o primeiro quadro. O alvo matematicamente correto não garante corte exato na tela. O mecanismo não compara conteúdo recodificado por outro provedor, não cria uma cena ausente e não garante equivalência editorial futura entre duas fontes.

## Contraprovas e correções após a primeira rodada

No [primeiro comparativo](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50703987547), a revisão `f92043b92` recuperou uma publicação tardia com 9,070 s de reserva observada na renovação de lista. O VOD com prazo explícito também foi recuperado. No ensaio combinado, a fonte de origem começou a fornecer mídia no clipe 56 e o primeiro bloco de destino reunia os clipes 55 a 59. A primeira implementação exigia o clipe 55. A posição observada cerca de 5 s depois da troca ainda estava 2,544 s atrás da última cena amostrada.

Na mesma execução, o servidor iniciou o segundo GET problemático em 42,106 s. O cliente encerrou a carga em 45,114 s, com 22,148 s de reserva. A lista avançou em 46,479 s e a segunda resposta do servidor ficou pronta em 52,009 s. O erro 2004 veio em 67,368 s. O evento no servidor não prova entrega da resposta ao cliente. Essa distinção motivou o ajuste do prazo. A primeira compilação de distribuição foi substituída antes da assinatura.

O teste persistente curto registrou 2 falhas fatais no controle e 3 na primeira candidata, com o primeiro 404 em instantes diferentes. Na [contraprova longa](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50704269114) ambos registraram 4. Para a segunda rodada, aumentei a observação dos casos curtos de indisponibilidade para 96 s, mantive o controle de 179 s e acrescentei trocas com janelas comuns e início parcial. [Resultados iniciais](C26/validacao/data/inicial).

## Laboratório com mídia numerada

Em duas rodadas, o leitor real da C26 fez requisições HTTP locais com reserva e relógio de publicação controlados. As decisões e os dados decodificados foram idênticos. Só os tempos variaram. O trecho recuperado tinha 1.253.020 bytes, os 360 quadros consecutivos 5.040 a 5.399 e os cinco marcadores de áudio 70 a 74. O SHA-256 dos bytes entregues foi igual ao da referência nos três casos de recuperação.

| Caso | Primeira rodada | Repetição |
|---|---:|---:|
| Republicação após dois 404 | 5,842 s | 5,860 s |
| Segundo 404 atrasado em 9,855 s | 10,705 s | 10,789 s |
| VOD com prazo do servidor | 1,808 s | 1,861 s |
| Ausência definitiva | 3 pedidos, 0 bytes | 3 pedidos, 0 bytes |
| Troca com bloco completo | 111,394 s de destino | 111,394 s de destino |
| Troca sem o primeiro trecho | 114,234 s de destino | 114,234 s de destino |

O ponto calculado coincidiu com a referência nas duas trocas. Alterar um byte de áudio, mudar o fim da parte conhecida ou exigir a entrada com pouca reserva vetou o alinhamento. [Medições](C26/validacao/data/prova.csv), [decodificação](C26/validacao/data/decodificacao.csv), [repetição](C26/validacao/data/repeticao) e [instruções de reprodução](C26/validacao/README.md). Os [108 testes locais selecionados](C26/validacao/data/regressao.csv) incluem 23 testes da C26.

### A ordem em que chegam os dados

Na [instrumentação da revisão intermediária](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50710974614) o leitor abriu o primeiro bloco de 1.257.908 bytes da fonte B **antes** da notificação da linha do tempo nos dois primeiros testes. Em ambos já existiam resumos dos trechos da fonte A e uma posição válida. Quando o manifesto chegou, a leitura desse bloco já havia começado sem comparação. No terceiro teste, a notificação chegou primeiro e a busca usou exatamente 111.442 ms. Isso contradiz a explicação de que o único problema era faltar o primeiro trecho da fonte A. [Sequência dos eventos](C26/validacao/data/intermediaria/ordem.txt).

A revisão `afc8795d1` dá uma oportunidade de até 100 ms para a notificação inicial chegar quando há uma referência da outra fonte e ainda falta o manifesto de destino. A espera ocorre no leitor HTTP do Media3, uma vez, sem segurar um monitor, abrir requisições paralelas ou bloquear a interface. A notificação ou a retirada da referência libera o leitor antes do limite. O teto é da espera pela notificação, não da duração total da troca. Em dispositivos muito lentos o prazo pode ser insuficiente.

Na prova local, quando a notificação foi emitida 25 ms depois de o servidor receber o GET, a leitura e a comparação duraram 45 e 39 ms e identificaram exatamente 111.394 ms nas duas rodadas. Quando o teste reteve a notificação até depois da leitura, o player entregou os 1.257.908 bytes em 120 e 124 ms e recusou a busca. O teste verificou a igualdade dos bytes nos dois caminhos. A ausência da playlist nessa ocasião não autoriza realinhamento tardio depois que a reprodução começa.

## Como foram medidos os resultados no Android TV

No GitHub Actions, os testes usam FullDebug em x86_64, Android API 36, com o mesmo conjunto de arquivos por par. O aplicativo passa por preparação, leitura HTTP local, Media3, decodificadores e superfície de vídeo. O servidor tem controle sobre as listas, os bytes, os atrasos e os códigos HTTP. O relógio e a ordem reais das tarefas variam entre máquinas. As duas versões recebem as mesmas regras de falha, sem exigência de que a requisição ocorra no mesmo milissegundo.

- Cada imagem válida identifica um quadro da mídia sintética de 24.000/1.001 quadros por segundo. O intervalo entre dois números de quadro corresponde a `Δ × 1001 / 24` milissegundos. A captura periódica pode deixar de ler imagens. `faults` conta falhas de amostragem. Não equivale ao número de quadros perdidos pelo decodificador.
- O erro inicial compara o primeiro quadro **amostrado** no novo player com o instante de conteúdo previsto no comando. Um valor negativo indica retorno a conteúdo anterior. `delta_0s` compara com a última amostra da origem. `delta_5s` mede a progressão do conteúdo desde essa mesma amostra cerca de cinco segundos depois do pedido. O intervalo de relógio está na coluna correspondente. Uma busca exata pode apresentar erro visual residual.
- O contador de erros fatais pertence ao Media3. O mesmo conteúdo ausente pode produzir vários erros se o aplicativo reabrir a fonte. A duração `bothMs` mede progresso conjunto dos contadores de áudio e vídeo, sem demonstrar sincronismo labial. `worstGap` é o maior intervalo sem esse progresso simultâneo. Uma pausa voluntária ou uma troca também pode ampliá-lo.
- Nos CSV, `sportGet` e `sport404` são observações do servidor. Uma resposta tardia pode ocorrer após cancelamento. A prova de leitura completa no aplicativo vem de `received`, e a prova de avanço vem das imagens e dos contadores. Os horários de `sportAction` são relativos à tentativa, e `detail=ms` registra a medida da ação. As colunas que indicam o próximo GET ou erro fatal são relações de ordem, sem atribuição automática de causa.

### Controle longo e tentativa de refutação

No [ensaio de duração](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50707820747) a revisão `86d36e367` tinha o mesmo código de reprodução de `996350387`. A alteração posterior de até 100 ms é exclusiva de uma troca com referência de conteúdo após busca, ausente nesse ensaio. Os números desta seção são da revisão intermediária. Para cada versão, cinco dos seis casos duraram cerca de 179 s. O sexto foi uma troca saudável de 26 s.

| Cenário | Erros fatais C25 / C26 | Maior intervalo sem avanço conjunto C25 / C26 |
|---|---:|---:|
| Duas ausências isoladas | 0 / 0 | 0,269 s / 0,245 s |
| Dois segmentos sempre ausentes | 5 / 5 | 23,998 s / 24,208 s |
| Troca automática mais falhas isoladas | 0 / 0 | 0,876 s / 0,991 s |
| Posição padrão imposta pelo teste | 0 / 0 | 1,019 s / 1,137 s |
| Alvo perto da borda imposto pelo teste | 1 / 1 | 3,315 s / 3,921 s |
| Troca saudável, sem falhas de rede | 0 / 0 | 1,451 s / 1,857 s |

Quando a ausência persistiu, houve 22 requisições de mídia nas duas versões e 8 respostas 404 registradas no servidor na C25 contra 9 na C26. O tempo com avanço conjunto foi de 146,226 s e 146,682 s respectivamente. O pedido adicional pode custar tráfego sem recuperar um segmento retirado. Não há evidência de melhora geral nessa condição.

Na troca automática perto da borda, sem deslocamento manual e sem identidade compartilhada, o player de destino recomeçou no ponto recomendado da própria janela. O primeiro quadro ficou 42,418 s atrás do pedido na C25 e 42,248 s na C26. Forçar o ponto conhecido pelo servidor de teste deixou apenas 467 ms e 340 ms de reserva mínima observada em reprodução e produziu um erro fatal por versão. Esse experimento demonstra por que os tempos absolutos do servidor sintético não são usados como atalhos no aplicativo. [Cenários](C26/validacao/data/display/cenarios.csv), [imagens](C26/validacao/data/display/cenas.csv) e [eventos](C26/validacao/data/display/eventos.csv).

### Ocorrências durante a validação

No [primeiro ensaio da segunda revisão](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50707556316), o comparativo do controle C25 terminou com falha ao fechar o servidor simulado enquanto havia uma resposta em espera. A instrumentação passou a aguardar o fim das respostas pendentes **após** a janela de medida, com prazo limitado. A execução da C26 completou. Em uma das seis migrações, no modo BLOCK com a opção de medição ativa, a instalação e a reabertura passaram, mas a instrumentação após reinicialização registrou `Process crashed`. Não havia pilha para determinar a causa. Acrescentei coleta restrita de quadros de exceção no teste de migração e repeti a matriz. Não atribuí a falha ao aparelho, ao aplicativo ou ao emulador sem evidência suficiente.

Na [repetição de instalação](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50710189591), todas as 24 etapas passaram, inclusive a reinicialização no modo que falhou. [Registros da repetição](C26/validacao/data/intermediaria/atualizacao.csv).

No [comparativo intermediário com o servidor corrigido](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50709775192), houve um erro fatal na C25 e nenhum na C26 em cada um dos três casos de recuperação adicional. Na C26, o recebimento integral demorou 10,655 s na publicação tardia, 11,271 s na troca combinada com resposta lenta e 2,310 s no filme com prazo do servidor. A indisponibilidade permanente por 96 s produziu três erros fatais em cada versão. A troca com segmento compartilhado registrou `verified`, o primeiro relógio de destino marcou 75.227 ms para o alvo de 75.227 ms e a primeira imagem ficou 15 ms à frente do alvo. No bloco reagrupado com início parcial, o relógio ainda voltou 6.006 ms. [Resultados da revisão intermediária](C26/validacao/data/intermediaria/repair/correspondencia.csv).

Na tabela `correspondencia.csv`, o alvo no instante da captura do player pode ser alguns milissegundos posterior ao comando do servidor. A coluna `primeiro_relogio_ms` usa a janela efetivamente observada no novo player. A coluna `seek_observado` pode ficar vazia se o alinhamento ocorreu antes da instalação do observador. Por isso, também foram verificados a ação de alinhamento, a posição, as imagens e a progressão depois da troca.

### Contraprova da ordem de abertura no Android TV

A [nova instrumentação](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50712938040) acrescentou registros em uma cópia temporária do FullDebug. Nos quatro casos o destino correspondeu à posição capturada na fonte anterior. Em três, o controlador antecipou a busca na preparação. No caso de atraso manual, a confirmação foi consumida no estado pronto. A fonte com bloco completo iniciou o GET antes de a interface receber o manifesto. O leitor conseguiu então comparar as cinco partes.

| Fonte de destino | Alvo na captura | Posição usada | Primeira imagem em relação ao alvo | Primeira imagem com reprodução ativa |
|---|---:|---:|---:|---:|
| Bloco completo | 108.972 ms | 108.972 ms | +596 ms | +596 ms |
| Bloco sem a primeira parte na origem | 112.034 ms | 112.034 ms | −6.929 ms | +370 ms |
| Após atraso manual | 114.229 ms | 114.229 ms | −9.124 ms | +10 ms |
| Mesmo segmento | 75.068 ms | 75.068 ms | +424 ms | +424 ms |

Na segunda linha, a imagem 3.960 apareceu em preparação a 1,617 s e 1,836 s. A 2,211 s o player já reproduzia e a leitura foi 4.135. Na terceira, a imagem 3.960 apareceu a 0,844 s e a imagem 4.179 já estava visível a 1,856 s. São quadros antigos que podem aparecer durante a troca. Isso não demonstra que o espectador tenha assistido novamente a 6,9 ou 9,1 segundos de vídeo. Nenhum desses testes registrou erro fatal. Os rótulos de diagnóstico podem alterar o tempo de execução. A decisão de distribuição considera também o comparativo normal, sem os registros extras.

[Eventos de abertura](C26/validacao/data/ordem.txt) e [comparação instrumentada](C26/validacao/data/diagnostico.csv). A coluna de reconhecimento por bytes se aplica ao bloco TS. A troca com segmento compartilhado usa o manifesto.

## Testes e preservação da instalação

[GitHub Actions de compilação](https://github.com/maurotrindade77/NuvioTV-Plus-actions/runs/50712781551) na revisão `afc8795d194c8cdeaa3dc31ee0284237a2ab85f2`, branch `nuviotv-tv-p755`. A execução verificou a configuração pública no APK minificado. [Resultados das suítes](C26/validacao/data/jvm.csv) e [testes específicos](C26/validacao/data/testes-c26.csv).

| Tarefa | Casos | Passaram | Ignorados | Falhas e erros |
|---|---:|---:|---:|---:|
| testFullDebugUnitTest | 4087 | 4086 | 1 | 0 |
| testFullReleaseUnitTest | 560 | 560 | 0 | 0 |

O caso ignorado está em `FrameRateUtilsAfrTest` e depende de acesso externo. As contagens são execuções de casos e podem cobrir o mesmo teste em variantes diferentes. Os 108 testes locais fazem parte dessas suítes e não foram somados aos resultados do Actions.

Na [matriz da revisão de distribuição](https://github.com/maurotrindade77/NuvioTV-Plus-actions/runs/50712768343), os testes FullDebug instalaram o controle 1110, fizeram atualização por `adb install -r` para 1111, reabriram e reiniciaram o emulador. As seis combinações de política HTTP (ALLOW, ASK, BLOCK) e medição ativa ou inativa passaram nas 24 etapas. Os testes conferiram perfis, preferências, favoritos, históricos, retomada, DNS, permissões, buffer, controles e registros sintéticos. O pacote de teste era `com.nuviodebug.com`. Essa prova não executou o APK de produção no aparelho físico. [Matriz detalhada](C26/validacao/data/atualizacao.csv).

## Distribuição e conferência independente

| Campo | Valor verificado |
|---|---|
| Arquivo | `NuvioTV-Plus-TCL-P755-Candidato-26.apk` |
| Identidade | `com.nuvioplus.tv.tclp755` · 1110 → 1111 · 1.2.0-beta.4-tcl-c26 |
| Arquitetura | FullRelease · armeabi-v7a · 28 bibliotecas ELF32 ARM |
| Tamanho | 72626673 bytes |
| SHA-256 do APK publicado | `dc39506b277029a675a7359616f12a18f061c1c3bc2addc1491e838282febe2f` |
| SHA-256 do certificado C25 e C26 | `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d` |
| SHA-256 antes de assinar | `181924f29a89ba55bd19485c4a92ab367be8eba41d765bc7843a534f558cd817` |

A [assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-actions/runs/50716612176) usou a referência `tcl-signing-v3`. O [envio ao rascunho](https://github.com/maurotrindade77/NuvioTV-Plus-actions/runs/50717459714) precedeu a publicação. Conferi o rascunho e baixei novamente o arquivo pela URL pública. O SHA-256 do artefato assinado, do rascunho e do download público coincidiu com o resumo declarado pelo GitHub. O APK tem um signatário, esquemas v2 e v3 válidos e alinhamento verificado por `zipalign -c -P 16 4`. A inspeção do manifesto e dos ELF confirmou a ABI exclusiva e o pacote. O conteúdo de cada arquivo interno, exceto os metadados de assinatura, corresponde ao artefato aprovado antes da assinatura. Os resumos das bibliotecas nativas coincidem individualmente com a C25. [C25](C26/validacao/data/control-receipt.json), [C26 distribuída](C26/validacao/data/public-receipt.json) e [execuções e identificadores dos artefatos](C26/validacao/data/acoes.json).

O [primeiro pedido de envio](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50716727255) não chegou a criar uma tarefa de upload durante a espera. O envio direto deste ambiente recebeu HTTP 401 de uploads.github.com e o rascunho continuou vazio. O Actions concluiu o reenvio do mesmo manifesto na execução 50717459714. A API ainda mostrava o primeiro pedido em fila e recusou o cancelamento como já concluído. A pré-release publicada contém exatamente um APK e sua soma coincide com a do artefato assinado.

Para atualizar, selecione o APK e confirme a atualização conservando o aplicativo instalado. Se o Android recusar a atualização, mantenha a C25 e os dados existentes. Registre a mensagem e o código exibido. A compatibilidade foi verificada pelos metadados, pelo certificado e pelo teste de migração emulado.

## Limites e teste físico recomendado

Mantenha a mesma fonte, configuração de áudio e rede em cada comparação. Registre horário, programa, canal ou posição do filme, fonte anterior e seguinte, atraso manual antes da troca, gravação das primeiras imagens e sequência dos eventos. Se possível, informe se o som repetiu junto com o vídeo ou se apareceu uma imagem estática antiga na preparação. Não compartilhe credenciais, endereços privados ou tokens.

A preservação dos bytes foi medida nos casos recuperados do laboratório. Os contadores e a resolução no emulador não medem sincronismo labial, taxa real de perda de quadros em ARM, custo de CPU de cálculo dos resumos na P755, HDR, Dolby, passthrough ou estabilidade prolongada com provedores reais. A publicação como pré-release é limitada às correções com evidência. Uma transmissão que não entrega a mídia necessária continua sujeita a falhas.
