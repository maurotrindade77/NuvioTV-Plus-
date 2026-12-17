# NuvioTV Plus · TCL P755 · Candidato 21

[Baixar APK ARM32](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-21/NuvioTV-Plus-TCL-P755-Candidato-21.apk) · [Pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-21) · [Recibo](C21/recibo.json) · [Roteiro da TV](C21/roteiro.md)

A lista inicial, Trocar fontes e as fontes de outro episódio agora oferecem os mesmos filtros de filme e série. É possível excluir a fonte atual do resultado sem interromper o vídeo. O diagnóstico temporário associa as tentativas à visita de consumo. A leitura progressiva recusa intervalos incorretos e aproveita dados já disponíveis durante uma busca paralela.

**Limite importante para transmissões ao vivo.** A C21 ainda pode repetir uma cena após uma lista HLS parada. A imagem demorou cerca de nove segundos para superar o trecho anterior no cenário sintético. Não houve validação em uma TCL física, na Multilaser, em 4K ou com provedores reais. O [estudo dos incidentes](C21/investigacao.md) separa os relatos históricos, as hipóteses e as medições.

| Entrega | Identificação |
|---|---|
| Variante | FullRelease minificada, apenas `armeabi-v7a`, 28 bibliotecas ELF32 ARM |
| Aplicativo | `com.nuvioplus.tv.tclp755` · `1.2.0-beta.4-tcl-c21` · código 1106 |
| Revisão compilada | [b45d8c4d21190266155b19e99940cd7caaaf7704](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/b45d8c4d21190266155b19e99940cd7caaaf7704) |
| APK público | `NuvioTV-Plus-TCL-P755-Candidato-21.apk` · 72.536.561 bytes |
| SHA-256 do APK | `255025303d21430c2f8219d8ec184851301fdf55ecff8ce28f14da3306f5ded7` |
| SHA-256 do certificado | `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d` |
| Testes e build | [Android TV](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50040625446) · [FullRelease](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50040646930) |
| Distribuição | [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50084335987) · [Envio](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50084576631) |

## A · Base e sequência

O trabalho começou na árvore limpa de `nuviotv-tv-p755`, em `7aec82fa2cfd44610176833556d3d1823a2ddfbf`. A diferença para a C20 publicada em `602b5535c86d349650cb0c1c6253e39ff72ccf0b` era documental. O controle foi compilado a partir da revisão publicada, com adaptação do instrumental de teste. A comparação histórica separada usa a C19 em `0f57e118f6e3a5b9816285456e9ddbc0df67a770`. O [diff da implementação](https://github.com/maurotrindade77/NuvioTV-Plus-/compare/7aec82fa2cfd44610176833556d3d1823a2ddfbf...b45d8c4d21190266155b19e99940cd7caaaf7704) abrange [65 arquivos](C21/arquivos.txt). A revisão documental posterior não integra o APK.

| Etapa | Run e conclusão |
|---|---|
| Base | [49927439010](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49927439010) · 69 execuções Android e 27 imagens antes do seletor |
| Seletor | [49929581687](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49929581687) · alterações de `97efe14ce`, testes de `6b909c339`. Passaram os 12 percursos e 8 verificações de navegação. A suíte principal passou na repetição após timeout paralelo. [49937724509](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49937724509) acrescentou chegada de lote, foco e reordenação. |
| Relógio e imagens | [49930011821](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49930011821) · primeira passagem curta com margem insuficiente para três buscas e ordem incorreta na conferência dos hashes. [49932644603](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49932644603) passou após correção do ensaio. |
| Transporte | [49930297370](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49930297370) · reprodução de bytes errados nas duas versões e falha na preparação de conexão reutilizada. [49934002424](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49934002424) · teste de intervalos aprovado com a proteção `4823c951d`. Aberturas interrompidas por falhas de instalação do SDK e desligamentos dos executores. O lote incompleto foi excluído das estatísticas. |
| Diagnóstico | [49934190175](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49934190175) · `94eed5bfb` e `f40f1c498`. Seletor, janela e quadro numerado passaram. Houve timeout paralelo, ausência do DNS na primeira página e instabilidade no teste de reset. |
| Busca paralela | [49934455980](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49934455980) · `7953d8576` isolou o consumo antecipado dentro do bloco. [12 execuções de leitura e 64 de vídeo](C21/ensaio-paralelo/android.xml) passaram. |
| Regressão antes de congelar | [49938300960](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49938300960) · 74 de 75 passaram, incluindo a página DNS. A resposta única de reset podia terminar antes de o player observá-la. O teste passou a aguardar o callback de erro. [49943023433](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49943023433) · 75 de 75, uma reabertura, zero buscas de add-on e avanço em 30 de 30 amostras. |

[Jobs e tentativas](C21/jobs.csv) · [Casos dos XML de instrumentação](C21/execucoes.csv) · [Sinais selecionados dos controles](C21/controles.csv). Uma execução interrompida pode não fornecer XML. A documentação conserva os resultados obtidos e não contabiliza saídas ausentes como aprovações.

## Rastreabilidade

| Item | Arquivos principais e testes | Resultado e limites |
|---|---|---|
| B1 | `app/build.gradle.kts`, matriz em `pr-full-debug-build.yml`, verificador ARM32 | Versão TCL 1106. Atualização de laboratório descrita em F. Instalação assinada sobre a C20 física pendente. |
| B2 | `ManualCatalog.kt`, `ManualSourceBrowser.kt`, `StreamScreen.kt`, `StreamSourcesSidePanel.kt`, `EpisodesSidePanel.kt`, `PlayerSourcePanelProjectionTest` | Mesma projeção para as três entradas. O cartão 1080p com áudio PT-BR precede o 4K japonês na preferência inicial. A ordem por resolução inverte a dupla. A legenda brasileira sozinha não atende ao filtro de áudio. |
| B3 | `C21Remote.kt`, `StreamFilterRemoteTest`, `StreamSourcesPanelRemoteTest`, `EpisodeSourcesRemoteTest`, recursos `manual_sources.xml` | Menus, retorno, foco, texto longo, seleção, lista vazia, RTL e fonte ampliada em Android. Validação da distância de leitura e resposta do controle físico pendente. |
| B4 | `SourceEvidence.kt`, `ManualStreamFilters.kt`, `PlayerRuntimeControllerTrackSelection.kt`, `ManualStreamFiltersTest` | Evidências de áudio, região, legenda, tipo, dimensões, varredura e atributos técnicos separadas. Informação declarada pode estar errada. A faixa observada se refere à mídia atual. |
| B5 | `StreamRepositoryImpl.kt`, `StreamSearchSessionCache.kt`, `StreamScreenViewModel.kt`, `CurrentStreamIndexTest`, `StreamSearchSessionCacheTest` | Origem, estado parcial e geração preservados. Casos de homônimos, renovação, URL compartilhada e seleção vazia. Identificação ambígua permanece uma limitação de fontes antigas. |
| B6 | `ManualCatalog.kt`, `StreamProviderGrouping.kt`, testes de projeção e filtros | Ordem por perfil na sessão, contagens sem o próprio critério, cálculo anterior à página, retenção da sequência e Reordenar. Não há medição de memória da TV. |
| B7 | `PlayerRuntimeControllerStreams.kt`, `ProductionPlaybackRecoveryTest`, `LiveWindowPlaybackRecoveryTest` e regressões JVM de autoplay e Usenet | Projeção manual separada da expansão de contingência. Navegação sem novas consultas, visitas ou trocas atribuídas ao painel. Canais mantêm a interface anterior. |
| B8 | `scripts/test-tcl-android-fixtures.sh`, `scripts/c17/check-c20.py`, XML e capturas abaixo | Verificação de seleção de métodos e artefatos. Uma exclusão preexistente na suíte JVM completa. |
| C | `C21Remote.kt`, `ManualCatalog.kt`, `PlayerSourcePanelProjectionTest`, provas de navegação | Matriz lógica e percursos reais discriminados abaixo. A execução instrumentada não reproduz todas as combinações lógicas. |
| D | `C21WindowStudyTest`, `C21DurationTest`, `LivePlaybackTrace`, `PlaybackUsageListener.kt` | A repetição existe em A e C. Os modelos de travessia e orçamento permanecem restritos aos testes. |
| E | `AttemptSummary.kt`, `PlaybackAttemptHistory.kt`, `PlaybackAttemptTraceDialog.kt`, `UsagePanel.kt`, `C21AttemptSummaryTest`, `C21ProgressiveRangeTest`, `C21RangeTest` | Resumo limitado, correlação temporária, prevenção de intervalos inválidos e busca paralela integrados. A causa do congelamento físico permanece aberta. |
| F | `scripts/c17/{lab,upgrade,timeline,duration}.sh`, `scripts/test-tcl-window-pairs.sh`, `C20UpgradeFixture.kt` | Controles comparativos, atualização sem limpeza, HD em tempo real e falhas preservadas. [Roteiro físico](C21/roteiro.md) pendente. |
| G | `pr-full-debug-build.yml`, `scripts/verify_tcl_arm32.py`, assinador protegido e `scripts/upload-tcl-candidate.py` | Recibos, verificação de assinatura e download público descritos em G. |

### Primeira campanha integrada · `05f15b16ab4611fb459cc82539dde0f292da3aa9`

O [laboratório inicial](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49947630535) aprovou 29 de 31 jobs na primeira tentativa. O [build inicial](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49947647790) passou. A distribuição dessa revisão foi descartada. Na C20, houve um timeout de `delayInsideWindow` e dois de `c17MovieParallel` em 462 e 690 s. Os três lotes afetados passaram na repetição prevista. Os [XML reduzidos](C21/primeira/android.xml) mantêm os casos iniciais.

O executor de aberturas recebeu sinal de desligamento em duas tentativas. No primeiro filme C21, três comandos foram retomados, mas em 9.720.523 ms de relógio o player chegou apenas a 9.422.705 ms. O teste detectou corretamente a duração insuficiente. Foram 224.894 quadros apresentados e 570 descartados. Na repetição com o mesmo limite, a posição chegou a 9.344.618 ms em 9.720.998 ms, com 821 descartes. O segundo resultado também ficou abaixo do mínimo. Não há prova da causa do desvio. [Amostras da primeira falha](C21/primeira/hd-iniciais.csv) · [Sessões](C21/primeira/hd-sessoes.csv).

A revisão `b45d8c4d2` alterou quatro arquivos de laboratório. As 24 rodadas de aberturas foram distribuídas entre seis executores, cada um comparando os quatro estados no próprio emulador. No filme, depois dos 162 minutos de relógio, a mesma sessão a 1× pode continuar até atingir pelo menos 9.600.000 ms de posição. O teste mantém as verificações de duração, áudio, imagem e comandos e falha se ultrapassar a margem de execução. O código de produção é idêntico ao da primeira campanha. Os dois fluxos completos foram disparados de novo.

Os números a seguir em B a E são da primeira campanha, salvo indicação em contrário. As capturas vinculadas são da revisão final. A seção F registra separadamente a validação da revisão distribuída.

## B e C · Seleção pelo controle remoto

A projeção calcula disponibilidade, classificação e contagens em toda a coleção. Uma opção dual pode entrar em dois idiomas e conta uma vez no total. A preferência de ordem do perfil fica na sessão. A página de 100 vale na lista inicial e em Trocar fontes. O outro episódio mantém a lista própria e conserva o add-on ao limpar. As três telas consomem os metadados já disponíveis. Os filtros não ordenam a fila automática.

Os testes lógicos cobrem tamanhos 0, 1, 100, 101, 137 e mais de 200, limites de página, o percurso 137 → 1 → 137 e o conjunto de 108 com 105 correspondências. O ensaio de 11 + 5 percorreu 16 posições × 3 telas × 3 ordens × 2 arranjos, totalizando 288 combinações de estado. No Android, em 12 percursos, o cartão inicial manteve o foco ao chegar o segundo lote e ao ir para a sexta posição. A navegação atingiu o quinto novo cartão e voltou. Outra chegada de 136 cartões deslocou o foco até o fim da coleção. O teste verificou a identidade após reordenar e confirmou que o movimento simples não recalculou a projeção.

| Capturas | Lista inicial | Durante o vídeo | Outro episódio |
|---|---|---|---|
| 720p | [Foco](C21/ui/panel-selector-720-standard/c21-INITIAL-top.png) | [Assistindo fora do filtro](C21/ui/panel-selector-720-standard/c21-CURRENT-filtered.png) | [Menu](C21/ui/panel-selector-720-standard/c21-EPISODE-menu.png) |
| 1080p | [Expandida](C21/ui/panel-selector-1080-standard/c21-INITIAL-expanded.png) | [Zero resultados](C21/ui/panel-selector-1080-standard/c21-CURRENT-zero.png) | [Filtro](C21/ui/panel-selector-1080-standard/c21-EPISODE-filtered.png) |
| Ampliado e RTL | [720p](C21/ui/panel-selector-720-large/c21-INITIAL-menu.png) | [1080p](C21/ui/panel-selector-1080-large/c21-CURRENT-top.png) | [1080p](C21/ui/panel-selector-1080-large/c21-EPISODE-expanded.png) |

As [87 imagens de laboratório](C21/ui) incluem 60 do seletor e 27 do coletor de regressão. O fundo vazio ao lado do painel pertence à atividade de teste. Há nomes abreviados nos cartões sem foco. Na execução instrumentada o tempo de tecla até a asserção de foco teve mediana de 842,5 ms em 720p e 1.022 ms em 1080p. Foram 1.673 de 1.822 e 1.819 de 1.864 quadros acima de 16,67 ms, respectivamente. É um custo alto no emulador. A medição inclui sincronização de Compose e trabalho da janela. Esses tempos não garantem fluidez na TV.

A [tabela de navegação](C21/primeira/navigation.csv) registra custo acumulado de composição, 13 a 17 projeções por percurso, 1 ou 2 descartes de composição e PSS de 363.666 a 379.099 KiB nos 12 percursos. A medição confirma o descarte observado, sem garantir a coleta de cada objeto. Nas instalações A/B/C/D, nenhuma consulta ou sondagem extra, nova visita ou troca foi atribuída à navegação. Na C21 com e sem coleta, a posição avançou 4.806 e 5.075 ms, com 73 e 76 quadros e 206 e 216 buffers de áudio. O percurso da C20 é mais curto. Não cabe inferir ganho de velocidade a partir desses totais.

## D · TV ao vivo

Nos [48 cenários por versão](C21/primeira/stagnation.csv) houve 18 casos de parada na origem com três avanços de lista e seis combinações de rota e vínculo. A primeira imagem amostrada após a reabertura ficou de 211 a 214 quadros atrás na C20 e de 210 a 214 atrás na C21. A espera mediana para ultrapassar o quadro anterior foi de 9.104 ms em A e 9.092,5 ms em C. A diferença é menor que o intervalo de amostragem. No primeiro caso C, o quadro 1654 foi seguido pelo 1440 e depois pelo 1656 em 8.991 ms, ainda na geração HTTP 1.

Em cada versão, 30 casos apresentaram travessia de imagem na última reabertura e ao menos 75 s de avanço audiovisual acumulado no contador do teste. Incluem os 18 anteriores, intermediário, sequência antiga, descontinuidade e remarcação. Uma referência remarcada pode enganar o relógio. O resultado positivo no fim não comprova cada transição intermediária. A sequência antiga produziu duas reaberturas. Nos três testes permanentes houve três mudanças de tentativa por caso, sem evidência de travessia. As seis respostas ou segmentos atrasados não provocaram reabertura. Os nove controles finitos chegaram ao fim.

[Travessias observáveis](C21/primeira/travessias.csv) · [Temporizadores](C21/primeira/temporizadores.csv) · [Eventos numéricos](C21/primeira/events.txt.gz). As amostras de continuidade indicaram verdadeiro em `channel` e falso nas demais rotas. O ensaio programa duas intervenções, aos 12 e 59 s. Nem toda intervenção produziu uma nova falha. O log do servidor permite comparar o publicado e o enviado ao manifesto visto no player. A aceitação ou rejeição de cada resposta duplicada e o instante exato de reset permanecem indeterminados quando não há sinal distinto.

Nos [ensaios de janela](C21/primeira/windows.csv) há 17 observações de perda com 1002 e duas tentativas e 16 de espera com uma. Os 33 registros de conclusão incluem repetição, com 7 de 7 amostras ativas e no mínimo 30.105 ms de observação. As campanhas de lista parada e perda de janela são diferentes. Os testes de modelo para orçamento e posição de retorno ficaram fora do player. Não se aplicou uma espera fixa, alteração de buffer ou salto automático.

## E · Diagnóstico e mídia sob demanda

O resumo de tentativa preserva marcos, contagens, descartes, primeira e última falhas e quatro buscas recentes. A ligação local com a visita expira com o diagnóstico. Os testes cobrem 39, 40, 41, 101, 150 e 500 eventos, paginação, troca antes do primeiro quadro, reabertura, cancelamento, expiração e saída. O limite continua em 40 eventos detalhados e três tentativas por perfil. O detalhe mostra quando faltam dados. As telas foram exercitadas nos modos de leitura do aplicativo. [Exemplo de consumo](C21/ui/c20-1080-large-detail.png) · [Tentativas](C21/ui/c15-attempt.png). O [estudo](C21/investigacao.md) explica as diferenças entre preparação, visita e medição e os controles de taxa.

Os [testes de vídeo](C21/primeira/vod.csv) incluíram filme saudável, série com 406 transitório e persistente, filme com 406 persistente, quatro toques em retroceder e quatro na seta esquerda, incluindo navegação no painel. A interrupção a 80% usou 720 s de um filme sintético de 900 s. Na suíte principal, após a retomada, houve 30.038 ms de avanço, 301 quadros e 941 buffers de áudio adicionais. Na simulação do episódio 7 da quarta temporada os dados eram fictícios. Essas medições não isolam a causa dos incidentes do usuário. A [validação da mídia](C21/transport.json) complementa os testes do player.

Em [três pares Android](C21/primeira/ranges.csv), a C20 entregou bytes errados em todos os intervalos deslocados e substituições de objeto simulados. A C21 recusou os seis casos. As duas versões leram corretamente 206 válido, 302 seguido de 206 válido e 200 integral, e recusaram 406 e 416. A checagem em `ProgressiveRangeCheck.kt` é limitada ao recurso de entrada e aos validadores disponíveis. A identidade de um objeto não pode ser confirmada sem evidência suficiente.

Em `ParallelRangeDataSource.kt`, a busca pode consumir bytes já disponíveis enquanto chega o restante do bloco. Para uma busca de 3 MiB em bloco de 6 MiB a 512 KiB/s, o intervalo foi de 11.929 a 11.981 ms em A e de 6.106 a 6.114 ms em C. Foram lidos 4.096 bytes corretos com duas requisições em cada medição, tanto em array quanto em buffer direto. O efeito apareceu no [experimento separado](C21/ensaio-paralelo/ranges.csv) e no integrado. Esse ganho é específico desse padrão de leitura.

## F · Revisão final b45d8c4d2

A verificação local usou JDK 17, SDK Android 36, Gradle Wrapper 8.13 e os pré-requisitos nativos. Os comandos concluíram com sucesso após correção de referências de compilação no desenvolvimento e uso de chave efêmera para o FullDebug local, como na CI. O FullRelease de distribuição foi assinado exclusivamente pelo fluxo protegido.

```sh
./gradlew --max-workers=2 :app:testFullDebugUnitTest :app:compileFullDebugAndroidTestKotlin :app:assembleFullDebug
./gradlew --max-workers=2 -PtclUnsignedRelease=true :app:testFullReleaseUnitTest
git diff --check 7aec82fa2..b45d8c4d2
```

| Verificação | Resultado |
|---|---|
| JVM local completa · [FullRelease](C21/release-local.csv) | 4.010 casos por variante, 4.009 aprovações e uma exclusão já existente em cada uma. |
| [FullDebug no Actions](C21/debug.xml) | 4.010 casos, zero falhas e a mesma exclusão. |
| [FullRelease dirigida no Actions](C21/release.xml) | 487 aprovações, sem exclusões. Inclui os 13 casos de `CurrentStreamIndexTest` e os novos testes de classificação, projeção, janela, resumo e intervalos. |
| [Android TV API 36](C21/android.xml) | 463 execuções exigidas em 136 lotes, contando repetições planejadas, variantes e estados de coleta. Os testes comuns a vários lotes não são casos únicos. |

O teste externo de `FrameRateUtilsAfrTest` para um MP4 real de debrid depende de credenciais. Nenhum cenário obrigatório depende dele. [Métodos por suíte e comparação com a C20](C21/methods.csv) · [Esperados, executados, falhos e omitidos por lote](C21/cobertura.csv). As execuções diretas via ADB de atualização e duração foram normalizadas no XML após validação dos recibos de instrumentação. Os XML das tentativas iniciais de uma repetição permanecem identificados por lote.

A primeira execução da matriz teve uma falha antes da instrumentação do sexto bloco de aberturas. As duas primeiras tentativas terminaram com código 255 logo após a inicialização do emulador. Na primeira há avisos do ADB. A terceira completou as quatro rodadas. As tentativas incompletas não forneceram casos e não receberam crédito. Na instrumentação de controle, `delayInsideWindow` excedeu o prazo em A e `c17MovieParallel` excedeu o prazo em B na primeira rodada e A na terceira, ambos em 462 s. A regra de repetição preexistente para esses timeouts executou novamente os lotes afetados com os mesmos limites. Os três passaram. O XML final inclui as 34 execuções dessas repetições, totalizando 497 registros, 494 aprovados e três falhas iniciais. Os ensaios de vídeo da C21 passaram nas três rodadas com coleta ligada e pausada.

### Atualização e telemetria

Os [recibos de instalação](C21/installed.csv) identificam SHA do código, hashes dos APKs de depuração e de instrumentação, código instalado e coleta. Na [atualização](C21/upgrades.csv) há doze fases, com preparação, atualização e reabertura para cada estado de coleta e cada transição. C19 → C20 passou de 1104 para 1105 e de esquema 1 para 2. C20 → C21 passou de 1105 para 1106 mantendo esquema 2. A instalação de teste foi atualizada sem desinstalar entre fases. Permaneceram dez registros, 11.000 bytes, tempos observados e preferência de coleta. O título removido continuou ausente e o respectivo total permaneceu em 600 bytes. O ensaio em x86_64 não exercitou dados pessoais ou o binário ARM32 assinado.

### Comparação em laboratório

A e B representam a C20. C e D representam a C21. A e C usam coleta ligada. B e D a mantêm pausada. Os oito blocos de cada estado alternaram ordem direta e inversa no mesmo emulador de cada par de blocos. A tabela mostra as medianas. O intervalo da CPU vai do menor ao maior valor observado.

| Estado | CPU em ms/s | Intervalo | PSS em KiB | Abertura do painel de consumo em ms |
|---|---:|---:|---:|---:|
| A | 99,8 | 84,8 a 160,3 | 389.196 | 719 |
| B | 98,8 | 84,4 a 160,0 | 389.115 | 635,5 |
| C | 97,6 | 87,3 a 197,6 | 389.911 | 668 |
| D | 98,2 | 93,3 a 163,1 | 390.112 | 628 |

Nos 32 blocos cada percurso transferiu 15.660.502 bytes, sem interrupções, com zero ou um quadro descartado. A dispersão não permite afirmar redução geral de CPU. A PSS mediana subiu menos de 1 MiB. Nos 48 testes de estresse, houve interrupções nos dois cenários adaptativos longos em todos os estados, entre 2.993 e 3.423 ms. [Amostras](C21/live.csv) · [Contrastes por ordem](C21/contrasts.csv) · [Painéis](C21/panels.csv).

Nos [percursos finais](C21/navigation.csv) a posição avançou 7.496 ms em C e 9.203 ms em D. As duas execuções mantiveram as quatro contagens de ações indesejadas em zero. O teste de foco teve mediana de 911 ms em 720p e 1.095,5 ms em 1080p, com 1.706 de 1.820 e 1.833 de 1.845 quadros lentos. Os [intervalos de busca paralela](C21/ranges.csv) ficaram entre 11.935 e 11.990 ms em A e 6.106 e 6.113 ms em C. Os [controles de janela](C21/windows.csv) tiveram 7 de 7 amostras ativas em cada registro e pelo menos 30.109 ms de observação. Os [marcos de vídeo](C21/vod.csv) distinguem a última posição confirmada do destino solicitado.

### Reprodução em tempo real

O [gerador](../../../scripts/c17/timeline.sh) produziu uma linha contínua de [9.900,015 s em H.264 e AAC](C21/probe.json) com marcadores temporais. Os seis executores de duração e falha verificaram os mesmos [3.300 hashes](C21/timeline.sha256) no host e no emulador. Cada sessão passou por uma verificação curta independente. O filme e o ao vivo usaram 1920 × 1080 a 1×. Houve comandos no início, no meio e perto do fim, com três retomadas por sessão. O player, a visita e a geração permaneceram os mesmos. O término foi controlado pelo ensaio antes do fim da mídia de margem.

| Sessão | Relógio em s | Quadros apresentados | Descartes | Buffers de áudio | CPU em ms/s | PSS mediana em KiB |
|---|---:|---:|---:|---:|---:|---:|
| Filme A | 9.720,485 | 233.015 | 0 | 455.620 | 84,2 | 401.617 |
| Filme C | 9.720,111 | 233.011 | 3 | 455.623 | 95,6 | 400.813 |
| Ao vivo A | 3.721,373 | 89.182 | 1 | 174.376 | 112,4 | 391.276 |
| Ao vivo C | 3.720,419 | 89.162 | 0 | 174.336 | 93,9 | 389.343 |

Os filmes atingiram posições de 9.707.928 e 9.707.964 ms em sessões independentes, sem precisar estender a duração inicial. Ambos registraram 826.163.724 bytes e uma tentativa. As sessões ao vivo registraram 312.739.338 e 312.486.298 bytes, também com uma tentativa. O player não forneceu o atraso absoluto ao vivo. O valor sentinela negativo de `liveOffset` significa indisponível. A posição se move com a janela. Não há demonstração de redução de atraso ou de repetição em um sinal comercial.

[Resumo das sessões](C21/hd-sessoes.csv) · [Amostras e comandos](C21/hd.csv) · [Falhas controladas](C21/stagnation.csv) · [Travessias](C21/travessias.csv) · [Temporizadores](C21/temporizadores.csv) · [Eventos](C21/events.txt.gz). Em 48 cenários por versão, 30 tiveram imagem posterior e mais de 30 s de avanço audiovisual medido após a última reabertura. Os 18 de parada na origem por versão voltaram a mostrar repetição, com mediana de 9.256 ms para ultrapassar a imagem anterior em A e 9.093 ms em C. Os controles de uma hora adicionais com mídia reduzida passaram nos quatro estados sem interrupções. Eles são registrados separadamente dos testes HD.

### Aberturas

Foram 24 rodadas com 54 aberturas cada. Cada grupo comparou A, B, C e D em ordem definida, incluindo inversões. O sexto grupo precisou de dois novos executores após duas saídas com código 255 na preparação do emulador. Na terceira tentativa, os quatro lotes passaram. O último resultado de cada um dos 36 jobs obrigatórios foi aprovado. A tabela mostra mediana e percentil 95 do primeiro quadro, em ms.

| Condição | Amostras por estado | A | B | C | D |
|---|---:|---:|---:|---:|---:|
| Nova, DNS frio | 60 | 194 / 603 | 190,5 / 424 | 195,5 / 407 | 186 / 399 |
| Nova, DNS aquecido | 60 | 151 / 202 | 139 / 235 | 138 / 245 | 137 / 208 |
| Reutilizada | 60 | 173 / 309 | 182,5 / 241 | 178,5 / 299 | 187,5 / 261 |
| Nova com 302 | 60 | 238 / 308 | 231 / 329 | 227 / 328 | 225 / 303 |
| Reutilizada com 302 | 60 | 178 / 270 | 182 / 263 | 181,5 / 257 | 187,5 / 241 |
| Grade compartilhada | 12 | 285,5 / 348 | 292,5 / 367 | 251 / 390 | 256,5 / 381 |
| Grade separada | 12 | 357 / 660 | 374 / 548 | 353 / 575 | 361,5 / 597 |

A [série completa](C21/openings.csv) separa conexões, redirecionamentos, DNS, mídia, capas e catálogo. O primeiro áudio mediano com DNS frio passou de 433 para 406,5 ms em A e C. Com 302 em conexão nova passou de 443 para 463,5 ms. Os [percentis e extremos](C21/stats.csv) variam conforme o cenário. Não há melhora geral comprovada de abertura. Não houve pausas nem perdas assinaladas nesses testes curtos. O servidor entregou 1.380.970 bytes de mídia por amostra. O medidor registrou esse total em A e C e zero em B e D. A reutilização foi conferida pela sequência da primeira requisição. Os [hashes da mídia curta](C21/media.csv) permitem conferir a identidade entre os jobs.

## G · Assinatura e distribuição

A consulta às releases e pré-releases confirmou o maior código anterior 1105 e a disponibilidade da tag. A branch e a tag leve `tcl-p755-candidato-21` apontavam para a revisão compilada na assinatura. Após aprovação da matriz, o assinador foi acionado na referência protegida `tcl-signing-v3`, em `f743d3c7edfecdf53a0faee33d4232cdd5189532`. A identidade do executor e do solicitante foi conferida. O ambiente `tcl-p755-signing`, as proteções e a chave original permaneceram inalterados.

O build verificou a configuração pública de login, o cliente TMDB, os componentes nativos, a minificação R8, os campos do extrator Matroska e o TMDB no APK minificado. O único artefato de entrada válido foi `17110519819`, com revisão e recibo. O arquivo APK interno sem assinatura tinha 72.440.774 bytes e SHA-256 `e354e5c145516d5050c85ab540ed415c7a1f3efb019b99397fd3fdc44fd8e3a0`.

O manifesto do [recibo](C21/recibo.json) liga tag, revisão, rascunho, assinatura, nome, digest e tamanho. Após o envio ao rascunho foi conferido o único ativo. O APK da pré-release foi baixado sem autenticação e comparado byte a byte ao APK assinado. Repetiram-se as verificações com `verify_tcl_arm32.py`, `aapt2 dump badging`, `zipalign -c -P 16 4` e `apksigner verify --verbose --print-certs`. Foram confirmados esquemas v2 e v3, signatário único, certificado, alinhamento, revisão em META-INF, ABI, pacote, versão e código. O aplicativo não é depurável e não solicita `REQUEST_INSTALL_PACKAGES`. A instalação física segue o [roteiro de validação](C21/roteiro.md).
