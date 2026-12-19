# NuvioTV Plus • TCL P755 • Candidata 22

[APK FullRelease ARM32](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-22/NuvioTV-Plus-TCL-P755-Candidato-22.apk) · [Pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-22) · [Recibo](C22/recibo.json) · [Roteiro físico](C22/roteiro.md) · [Investigação e falhas](C22/investigacao.md)

## Identidade e atualização

| Campo | Resultado conferido |
|---|---|
| Pacote | `com.nuvioplus.tv.tclp755` |
| Versão | `1.2.0-beta.4-tcl-c22` • 1107 |
| Distribuição | `NuvioTV-Plus-TCL-P755-Candidato-22.apk` • 72.602.097 bytes • somente armeabi-v7a |
| SHA-256 público e assinado | `acd10f1c64b422a58e6d13dc6ed0253492317b83a45e3a034378563a17bb6eb4` |
| SHA-256 antes da assinatura | `f161fc4fb928af13181fb0478e4455ffa7023bd3f670dd02b5dddea64a14cb77` • 72.505.862 bytes |
| Certificado único SHA-256 | `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d` |
| Código compilado | [7b34494ab2b34dd9db773e0852f7e21b9226249b](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/7b34494ab2b34dd9db773e0852f7e21b9226249b) • `nuviotv-tv-p755` • `tcl-p755-candidato-22` |
| GitHub Actions | [Integrado](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50503482159) · [FullRelease](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50503492070) · [Assinatura](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50531321897) · [Anexo](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50531426099) |

**A. Compatibilidade estática verificada.** A C21 publicada tem SHA-256 `255025303d21430c2f8219d8ec184851301fdf55ecff8ce28f14da3306f5ded7`. Mantidos pacote, certificado e as 28 bibliotecas ELF32 ARM com os mesmos bytes. O código sobe de 1106 para 1107. A versão distribuída passou nas verificações v2 e v3, alinhamento e ABI. O download público coincidiu byte por byte com o artefato assinado.

**B. Migração no Android TV emulado.** [Instalações de teste](C22/upgrades.csv) cobrem semeadura, atualização sobre o mesmo pacote e nova abertura após encerrar o processo com medição ativa e pausada. As três rotas somam 18 execuções. Na C21 → C22 foram verificados esquema 2, 10 registros, 11.000 bytes, preferências, isolamento em três perfis sintéticos, origem compartilhada, favoritos, recentes, retomada e bloqueio HTTP. A comparação usa FullDebug x86_64 e o pacote de depuração `com.nuviodebug.com`. Os testes usam os armazenamentos exercitados pela instrumentação. Não simulam todos os serviços externos, credenciais reais e combinações de contas do usuário.

**C. Atualização física pendente.** Nenhuma TCL P755 ARM32 estava acessível. Instale sobre a C21 sem remover nem limpar dados. Pare se o Android solicitar desinstalação ou indicar certificado incompatível. Confira os perfis, o histórico e a retomada depois de reabrir e reiniciar. Não houve instalação em televisão pessoal.

## Recursos e limites

| Área | Estado e operação |
|---|---|
| Fileira de origens | Ativa na seleção inicial, em Trocar fontes e nas fontes de outro episódio. Use as laterais na fileira ou nos cartões e as verticais para mudar de região. A seleção altera a lista. Confirme um cartão para trocar a mídia. Todos conserva os outros filtros. Limpar restaura o conjunto. |
| Ordem | Ativa. PT-BR primeiro permanece padrão. A quarta opção, Resolução e tamanho, conserva a elegibilidade e ordena por resolução e tamanho declarado positivo decrescentes. Empates preservam a ordem de chegada. Não há sondagem para descobrir o tamanho. |
| Estatísticas e marcação | Ativas nas ações adicionais. Voltar fecha as estatísticas. Dados como codec, reserva, descartes, trilhas e atividade de rede dependem do que o motor expõe. Marcar problema usa o histórico local quando a coleta está ativa. |
| Atalhos | Opcionais e sem tecla atribuída inicialmente. Em Ajustes → Reprodução → Atalhos e diagnósticos locais, configure toque ou pressão longa nas cores, F1 e F2 para Estatísticas e Marcar problema. É possível ocultar e reordenar velocidade, proporção, marcação e estatísticas e restaurar o padrão. |
| Incidentes | Ativos por perfil quando a medição está ativa e o registro local é permitido. A janela guarda até 64 eventos prévios em até 120 s e observa até 30 s após a marca, com até 96 linhas por registro. Até três registros por 24 h. Interrupção do processo pode deixar registro parcial. |
| Histórico de add-ons | Até 160 respostas por perfil em sete dias. Separa catálogo, fontes, renovação e mídia. Permite desligar e limpar. A associação a uma origem não comprova a causa. Pode faltar o início de uma sessão enquanto as preferências são carregadas. |
| Pesquisa | Parcial. Pesquisar ajustes em Reprodução leva a sete destinos conforme disponibilidade, incluindo áudio, legenda, buffer, DNS, ferramentas e dois diagnósticos. Não cobre todos os Ajustes. |
| Assistidos | Atenuação opcional dos cartazes concluídos na Página inicial. Mostrar permanece o padrão. |
| Continuidade | Ativa a invalidação de esperas obsoletas por comando, tentativa e sessão. Uma espera com reserva positiva pode exibir controles em vez de avançar automaticamente. Permanecem os limites de recuperação da C21. Os sinais de 5 e 12 s e de saída incerta são diagnósticos. Não autorizam novos saltos, trocas de faixa, motor ou origem. |

[Inicial](C22/ui/panel-selector-1080-standard/c21-INITIAL-all.png) · [Fonte atual](C22/ui/panel-selector-1080-standard/c21-CURRENT-distant.png) · [Episódio](C22/ui/panel-selector-1080-standard/c21-EPISODE-filtered.png) · [Todas as capturas](C22/ui) · [Controle](C22/controle-ui)

Os nomes das imagens conservam o prefixo histórico do teste. A revisão vem de [installed.csv](C22/installed.csv). A [comparação de geometria](C22/geometria.csv) considera cartões sintéticos inteiros em 720p e 1080p, dois tamanhos de texto e duas direções. A medida de tecla até desenho do foco pertence à interface. Não mede atraso do painel físico da TV.

## Método

Partimos de `e2b6ecd3a`, que já continha a documentação da C21. O controle de produção é `b45d8c4d21190266155b19e99940cd7caaaf7704`. O [diff do desenvolvimento](https://github.com/maurotrindade77/NuvioTV-Plus-/compare/e2b6ecd3a...7b34494ab) abrange 73 arquivos. Os testes instrumentados e a mídia sintética comum são preparados em uma árvore separada para o controle. Os arquivos centrais são `ManualSourceBrowser.kt`, `ManualCatalog.kt`, `PlaybackIncidents.kt`, `TvTools.kt`, `RecoveryIntent.kt`, `PlaybackSourceRenewal.kt`, `ParallelRangeDataSource.kt`, `PlayerToolSettings.kt` e `LocalSettingsSearch.kt`. O commit que acrescenta este relatório é posterior ao APK. O projeto Mobile e as proteções de assinatura ficaram fora das mudanças.

- [Protocolo prévio](C22/protocolo.md) e [contrastes por bloco](C22/contrasts.csv). A e B representam C21, C e D representam C22. A e C usam medição de consumo ativa. B e D a pausam. Pausar a medição também interrompe a nova coleta. Não há desenho fatorial completo que identifique o custo causal de cada mudança. Os tempos de máquinas diferentes têm variação substancial.
- [JVM local por método](C22/jvm-local.csv) · [Comparação do CI por método](C22/methods.csv), [FullDebug](C22/debug.xml), [subconjunto FullRelease do CI](C22/release.xml), [Android](C22/android.xml) e [cobertura por ensaio](C22/cobertura.csv). FullDebug e FullRelease locais têm 4.025 casos cada, 4.024 aprovados e um ignorado por depender de URL externa real. No CI foram 4.024 aprovados e o mesmo ignorado em FullDebug, além de 502 aprovados em 85 classes de FullRelease. O arquivo de métodos identifica as classes do subconjunto. As provas diretas via instrumentação são normalizadas no XML com base nos resultados e verificações de instalação.
- [Árvores e artefatos](C22/arvores.csv), [mídia](C22/media.csv), [linha de tempo](C22/timeline.sha256), [amostras de áudio da fonte](C22/audio-markers.csv), [observações](C22/events.txt.gz) e [método de recálculo](C22/comparar.py). A marca de imagem é lida na superfície do emulador. O AAC da fonte foi verificado separadamente fora da reprodução. Contadores, relógio de áudio e seleção de faixa não demonstram retorno audível, sincronismo labial ou passagem acústica pela mesma cena.

## Verificação reproduzível

```sh
./gradlew --max-workers=2 -PtclUnsignedRelease=true :app:testFullDebugUnitTest :app:testFullReleaseUnitTest --stacktrace
./gradlew --max-workers=2 -PtclUnsignedRelease=true :app:assembleFullDebug :app:assembleFullDebugAndroidTest --stacktrace
# FullRelease com configuração pública no GitHub Actions
./gradlew -PtclUnsignedRelease=true :app:assembleFullRelease --stacktrace
APK=NuvioTV-Plus-TCL-P755-Candidato-22.apk
apksigner verify --verbose --print-certs "$APK"
aapt2 dump badging "$APK"
zipalign -c -P 16 4 "$APK"
python3 scripts/verify_tcl_arm32.py "$APK"
sha256sum "$APK"
python3 docs/optimization/tcl-p755/C22/comparar.py
python3 docs/optimization/tcl-p755/C22/medir_ui.py
```

A compilação usou `tcl_unsigned_release` e a matriz usou `tcl_android_fixtures_only` com `tcl_lab_stage=integrated`. A identidade pública e o cliente TMDB foram verificados no fluxo do projeto. O fluxo protegido da tag `tcl-signing-v3` assinou o APK. O manifesto e seu identificador de blob estão no recibo. O anexo foi conferido no rascunho antes de publicar a pré-release.


## Resultados da revisão 7b34494ab

### Abertura, navegação e carga

[1.296 aberturas](C22/openings.csv) · [Estatísticas de todas as condições](C22/stats.csv) · [Navegação](C22/navigation.csv) · [Métricas](C22/metricas.csv) · [Cálculo](C22/metricas.py)

Os 37 jobs da matriz foram aprovados após a repetição da sessão ao vivo da C21. A auditoria identificou 483 casos finais em 146 lotes. O XML inclui ainda o primeiro par com uma falha e um sucesso, totalizando 485 registros. As tentativas interrompidas sem XML final aparecem no histórico de jobs e nas amostras iniciais.

Os valores da tabela estão em ms, com coleta ativa e mídia sintética. O evento de áudio corresponde a `onAudioPositionAdvancing`. Cada coluna de tempo mostra mediana e p95 pelo posto superior, com p95 apenas para n ≥ 20.

| Cenário | n por versão | Primeiro quadro C21 | Primeiro quadro C22 | Relógio de áudio C21 | Relógio de áudio C22 |
|---|---:|---:|---:|---:|---:|
| Fria | 60 | 190 / 453 | 194 / 437 | 398 / 822 | 391,5 / 772 |
| Aquecida | 60 | 137,5 / 199 | 144 / 194 | 345 / 571 | 351,5 / 598 |
| Reuso | 60 | 182,5 / 235 | 180,5 / 234 | 384,5 / 579 | 385,5 / 615 |
| Fria com 302 | 60 | 219 / 289 | 233,5 / 351 | 430 / 669 | 460 / 725 |
| Reuso com 302 | 60 | 172 / 265 | 188 / 237 | 381 / 579 | 388,5 / 647 |
| Carga compartilhada | 12 | 267 | 265,5 | 503,5 | 524 |
| Carga separada | 12 | 376 | 361,5 | 678 | 701,5 |

Nenhuma perda ou estagnação foi registrada no conjunto de aberturas. Houve 27 descartes de vídeo nas quatro modalidades somadas. A pior abertura fria de A foi 715 ms e a de C foi 1.095 ms. Os quatro extremos acima de 700 ms ocorreram no índice zero de cada sequência. A separação exploratória dos 54 demais casos por versão deu medianas de 183,5 e 187,5 ms e p95 de 264 e 254 ms. Os extremos permanecem na tabela principal. O custo de alguns redirecionamentos piorou e não há ganho geral comprovado.

Na matriz das três superfícies, foram oito medições por tela de tecla até desenho na C22. Medianas da seleção inicial, fonte atual e episódio foram respectivamente 17, 30,5 e 17,5 ms. O intervalo total foi de 17 a 35 ms. O tempo até a ociosidade é medido à parte. Não existe medição da fileira na C21 porque ela não tinha esse controle. Nenhum dos 48 pares comparáveis perdeu um cartão inteiro. Em Todos, a C22 mostrou 6/5 cartões na inicial, 5/3 em fonte atual e 4/3 em episódio, com texto padrão/ampliado. As 195 imagens da candidata incluem 168 da matriz, em oito configurações e sete estados das três superfícies, e 27 do conjunto principal.

Oito testes de navegação passaram. Nas sondas com o player em atividade houve avanço da posição, de quadros e de buffers de áudio nas quatro modalidades, sem novas visitas, consultas, sondagens ou trocas de instância. No modo C, a posição avançou 11.703 ms com 173 quadros e 496 buffers. O tempo de abertura do painel medido nos [blocos](C22/panels.csv) teve medianas de 596 e 594,5 ms, oito amostras por versão. A instrumentação cobre um conjunto específico de teclas, botões e telas.

### Estabilidade e consumo

[Transmissões e blocos](C22/live.csv) · [Contrastes das três campanhas](C22/pares-tres-rodadas.csv) · [Amostras das três campanhas](C22/blocos-tres-rodadas.csv) · [HD](C22/hd-comparativo.csv)

| Medição nos oito blocos por modalidade | A | B | C | D |
|---|---:|---:|---:|---:|
| CPU mediana em ms de processo por segundo | 78,127 | 78,548 | 88,839 | 91,706 |
| PSS mediano em KiB | 389.768,5 | 389.514,5 | 390.484,5 | 390.231 |
| Maior descarte por bloco | 0 | 1 | 1 | 3 |
| Interrupções em ms | 0 | 0 | 0 | 0 |

A diferença das medianas de PSS ficou abaixo da margem de 2.048 KiB. A diferença de CPU de 10,712 com medição ativa e 13,158 com medição pausada excedeu o sinal de investigação de 10,309. As medianas das diferenças por par foram 5,473 e 5,326. Os pares com medição ativa variaram de −24,332 a +25,104. Nas duas integrações anteriores as diferenças das medianas com medição ativa foram +5,697 e −0,653. As revisões intermediárias e a variação entre executores limitam a comparação. Há sinal de custo e de descartes a acompanhar, sem comprovação de equivalência ou de ganho. Os quatro ensaios de cerca de 61 min em 180p tiveram zero interrupções e zero descartes. Nos dois cenários adaptativos com falha longa e medição ativa, as pausas somaram 3.198 e 3.105 ms na C21 e 3.239 e 3.201 ms na C22, uma sessão por cenário.

No filme 1080p a C21 precisou de 10.185.491 ms para chegar a 9.600.051 ms de posição, com 6.829 descartes. A C22 precisou de 9.720.309 ms para 9.707.865 ms de posição, com três descartes. As duas mantiveram o player, 1×, a faixa de áudio selecionada e os três comandos atendidos. A primeira integração da C22 teve 10.340 descartes. A repetição independente teve 579. A variação de execução é grande demais para atribuir ganho de cadência à candidata. A [série de HD](C22/hd-amostras.csv) inclui CPU, PSS, heap Java e nativo, contagens de GC, atraso da thread principal e descartes. A C22 completou a transmissão de 62 min com uma tentativa e um descarte, em 1080p. A primeira execução do controle C21 perdeu a informação de formato após a amostra de 2.070.550 ms, com 3.378 descartes até então. A tentativa incompleta permanece separada. Na repetição, a C21 terminou 62 min em 1080p com uma tentativa, um descarte e três comandos atendidos.

### Vídeo sob demanda, intervalos e janela ao vivo

[Vídeo sob demanda](C22/vod.csv) · [Intervalos](C22/ranges.csv) · [Janelas](C22/windows.csv) · [Campanha HLS](C22/stagnation.csv) · [Reaberturas](C22/travessias.csv) · [Recálculo](C22/recalculo.csv)

- Os 192 casos de vídeo sob demanda incluem 180 com retomada e fase estável, todos sem marcação indevida de conclusão. Doze tratam de saída e reabertura. Entre a amostra anterior e a retomada, a mediana no 406 transitório da série foi 2.919 ms na C21 e 2.904 ms na C22. Na interrupção a 80% do filme, 316 e 361 ms. Na leitura paralela, 1.458 e 1.418 ms. São três observações por versão com coleta ativa e incluem o tempo de injeção.
- Houve 24 recusas corretas de respostas inválidas e 18 leituras válidas verificadas em seis rodadas. As 12 buscas paralelas exigiram duas requisições e conferiram 4.096 bytes cada. O leitor mantém as proteções da C21 para intervalos e troca do recurso. A alteração no descarte de buffers e seu teste de reprodução estão em [investigacao.md](C22/investigacao.md).
- O controle A excedeu o prazo em `delayInsideWindow` no primeiro par. As duas provas desse par passaram na repetição. O lote final contém 32 casos. A recuperação do erro 1002 com medição ativa teve medianas de 10.924 e 11.118 ms em três ensaios por versão. No cenário de duas perdas houve uma amostra por versão, de 21.967 e 21.847 ms. Todas as observações registradas mantiveram a instância e tiveram ao menos 30 s de acompanhamento sem consulta adicional.

| HLS sintético | n por versão | C21 na campanha final | C22 na campanha final |
|---|---:|---:|---:|
| Origem | 18 | 9,078 s | 9,053 s |
| Proxy | 3 | 9,040 s | 9,054 s |
| Playlist antiga | 3 | 25,556 s | 25,983 s |
| Descontinuidade | 3 | 9,074 s | 9,289 s |
| Tempos reescritos | 3 | 12,168 s | 11,887 s |

Na tabela, o tempo é a mediana visual desde a primeira imagem da primeira reabertura até superar a cena anterior na última tentativa. Os 30 casos recuperáveis de cada versão cruzaram o marcador de imagem e registraram ao menos 30 s de progresso acumulado após o critério temporal com avanço dos dois contadores. São medidas distintas. Os seis controles lentos e nove finais legítimos não reabriram. Os três permanentes em cada versão tiveram três reaberturas, sem retorno sustentado.

O recálculo histórico da C21 dá 9,093 s para origem e 25,818 s para playlist antiga, ou 15,257 s ao excluir a primeira tentativa. Na C22, considerar apenas a última tentativa reduziria artificialmente 25,983 s a 15,425 s. Nos tempos reescritos, a imagem ultrapassou o ponto anterior 3,228 s depois do critério temporal na C22, contra 3,372 s na C21 atual e 3,238 s no histórico. Há repetição de cenas. A [prova complementar](C22/fronteira.csv) reproduziu também uma lacuna de cerca de 12 s em ambas quando a janela mudou entre requisições. Não há garantia de continuidade integral.

## Limites da candidatura

Este é um laboratório sintético, sem teste físico ARM32, sem validação de ESPN, SporTV, BestCine ou Fênix TV. Sem TCL, Multilaser ou TX3 Mini não se confirmou qualidade de imagem, som audível, 4K, HDR, Dolby Vision, passagem direta, cadência física, sincronismo, mudança de saída ou controle real. O laboratório não cobre todas as combinações de túnel, áudio puro, imagem estática ou cinza, perda de uma única saída, idiomas, índices de faixa invertidos, legendas e atraso, permissões e comandos durante recuperações concorrentes. Há cenários de modelo que não foram exercitados de ponta a ponta. A espera de 12 s continua somente em observação.

Também não houve campanha equivalente ao HLS longo para DASH ao vivo, RTSP, MPV, debrid real, torrents, Usenet e todas as rotas locais. Não se demonstrou retorno sem lacunas, correção de provedores, equivalência de consumo nem redução universal de travamentos. A próxima decisão sobre essas intervenções depende das medições no aparelho. Acompanhar principalmente perda de janela, recuo, falha permanente, pausa e limpeza do histórico, memória e custo dos painéis.

**Conclusão.** A C22 está apta como candidata de teste para a TCL P755. A validação do hardware permanece pendente. O certificado, a ABI, o controle manual de fontes, os limites de recuperação ao vivo e as proteções de transporte da C21 foram preservados.
