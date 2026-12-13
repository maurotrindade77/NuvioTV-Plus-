# NuvioTV Plus · TCL P755 · Candidato 17

## Decisão de engenharia

Corrigida a persistência de destinos de busca recusados pelo servidor. A recuperação rápida da janela HLS funcionou na bancada e foi preservada. Os dados da TV ainda não permitem identificar por que o BestCine deixou de abastecer a ESPN ou por que o FênixPlus devolveu 406. A ausência de uma falha no emulador não exclui uma falha no aparelho.

- Branch única `nuviotv-tv-p755`. Controle imutável `a863ec98b9a2fc1d3d25e894f76437e44880b9ee`. Partida limpa em `04c8720713807c8871d5a7da0c8a8dbc8ac25413`, com a documentação da C16 mantida.
- Código compilado [b051452f342bd8f58319d97d4915f46f5437fbf8](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/b051452f342bd8f58319d97d4915f46f5437fbf8). Tag leve `tcl-p755-candidato-17`. O relatório é posterior ao APK.
- [Caracterização da C16](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49035437579) em worktree da C16 com o suporte de teste de `7f8d974f5`. [Protocolo prévio](../../../scripts/c17/README.md). [Android TV e comparações](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49037016163). [FullDebug e FullRelease](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49037018737).
- Instrumentação em `ProductionPlaybackRecoveryTest`, `WindowPairTest`, `WindowBoundaryTest` e `C17Live.kt`. Servidor MockWebServer por teste, sem acesso a provedores particulares. Android TV API 36 x86_64, FullDebug, 1920 × 1080, dois núcleos, 2.304 MiB, SwiftShader, sem saída de áudio, sem contas. Cada rodada reinstala os APKs de teste. O controle recebeu só instrumentação, mídia, configuração pública e prebuilts verificados. Conferência do SHA por rodada e diff de produção vazio.
- Para repetir, executar `gh workflow run pr-full-debug-build.yml --ref nuviotv-tv-p755 -f tcl_android_fixtures_only=true` e separadamente `-f tcl_unsigned_release=true` no mesmo commit. [Executor](../../../scripts/test-tcl-android-fixtures.sh), [pares](../../../scripts/test-tcl-window-pairs.sh) e [preparo](../../../scripts/c17/lab.sh). O runner gera a mídia e confere o MP4 dentro do APK de instrumentação. Os TS conferem byte a byte entre as duas rodadas de uma hora e dentro dos pares curtos. A comparação adicional de estresse usa a mesma receita, com a ressalva de hashes abaixo. Entre jobs o hash do MP4 pode mudar. Na comparação direta o controle e a candidata usam o mesmo arquivo. [Hashes e ensaios FFmpeg](C17/media/).
- No Cloud, `bash scripts/c17/gerar-midia.sh`, `python3 scripts/c17/validar.py` e `bash scripts/c17/live.sh` em área de teste. FFmpeg confirmou quatro regiões com 302 e 406 em A, 206 e hashes de áudio e vídeo iguais ao controle direto em B. APKs de teste compilados via Gradle, sem KVM local. Na revisão final `:app:compileFullDebugAndroidTestKotlin` e `:app:testFullDebugUnitTest` com `*C17Playback*`, `*PlaybackRedirectTest.c17*`, `*LivePlaybackTraceTest`, `*PlaybackAttemptHistoryTest`, `*ParallelRange*`, `*RelativeSeekTargetTest` passaram, 32 testes. Na criação do teste de retenção o relógio falso fechou a sessão antes das falhas. O teste falhou e foi corrigido avançando o relógio, sem retirar as asserções.

## O Mentalista e a recusa da leitura

A sessão de campo 3e472661 registra o 406 da carga 6 antes do último comando e outros cinco na carga 7. O intervalo de 757 ms cruza o agendamento de 700 ms em `scheduleProgressSyncAfterSeek`. A leitura de `currentPosition` podia refletir o destino provisório do Media3. Tanto o salvamento periódico quanto a saída, via `flushPlaybackSnapshotForSwitchOrExit`, podiam gravá-lo. O timeout de outra abertura f2bf6abb não demonstra a mesma causa.

Em `PlayerRuntimeControllerPlaybackEvents.kt`, `VodSeekObservation.kt`, capítulos, listener de READY e liberação, a posição usada para progresso passa a ser a última preparada enquanto a nova leitura está pendente. Se nem a anterior estava pronta, evita-se inventar uma posição. O controle acompanha a instância, sobrevive aos comandos em sequência e é limpo após o salvamento de saída. READY em pausa intencional permite salvar sem exigir avanço. O diagnóstico distingue READY de avanço posterior. O comando, a prévia e a possibilidade de trocar voluntariamente continuam disponíveis. Sem mudança no motor MPV, na cadência de comandos, nos limites de retentativa ou no contrato HTTP.

**Contraprova em ms.** No piloto o episódio tocava em 691028. O app persistiu 576000 antes de a leitura final terminar e 462000 durante a recusa. Saiu e reabriu em 463379. No novo controle, 691055 → 462000 → 463420. Na C17, 691063 → 691063 → 692699. No segundo emulador, 691024 → 691024 → 692446. A mídia voltou a responder na reabertura, com `startFromBeginning=false`. O filme saudável reabriu em 468999, 468579 e 469002. Nunca se marcou a conclusão indevidamente nesses casos.

### Seis métodos exigidos

Avanço da posição em ms na observação de 5,2 s. Todas as células representam aprovação com novos quadros, áudio selecionado, sem indicador de carregamento ao fim e sem erro terminal. A primeira C17 da tabela foi instalada após a C16 no job de comparações. A segunda foi instalada em outro emulador limpo.

| Método | C16 | C17 | C17 independente | Observação |
|---|---:|---:|---:|---|
| c17MovieHealthySeek | 5203 | 5193 | 5150 | Quatro destinos, retorno em A |
| c17SeriesTransient406 | 5216 | 5196 | 5209 | Duas recusas, erro no player, recuperação em A |
| c17SeriesPersistent406Switch | 5247 | 5204 | 5053 | B tocou e A não voltou |
| c17MoviePersistent406Switch | 5208 | 5079 | 5014 | B tocou e A não voltou |
| c17SeriesShortRewindKeys | 5212 | 5129 | 5186 | Quatro pares REWIND |
| c17SeriesShortLeftKeys | 5218 | 5195 | 5197 | Quatro pares DPAD_LEFT |

[Rodadas VOD](C17/vod.csv) e [eventos locais sanitizados](C17/events.txt.gz) incluem tempos realizados, offsets, recusas, posições e quadros. MP4 de 900 s, H.264/AAC, início estabilizado perto de 690000, alvos 593958, 583531, 575189 e 462259, instantes solicitados 0, 156, 352 e 1109 ms. O recuo de 112930 ms foi imposto apenas nos estímulos absolutos. Quatro toques curtos a partir de 691 s levaram a aproximadamente 650–653 s. `PlayerScreen` envia passo em REWIND e prévia com confirmação ao soltar ESQUERDA. `PlayerScrubRates` cresce de 10 para 20, 30 e 60 s a partir das repetições 3, 8 e 15. O passo negativo usa PREVIOUS_SYNC, positivo NEXT_SYNC, prévia e barra CLOSEST_SYNC, capítulo EXACT. A cadência não demonstra ação de um monitor de 15 segundos.

Nos extras, a primeira recusa foi observada antes do quarto comando. Na C17 pareada, abrir Fontes pela ação do controlador e enviar Voltar pela interface levou 436 e 224 ms no ensaio ordenado. Na execução independente, 205 e 236 ms. Foram exercitados cancelamento da prévia, direção invertida, tecla mantida em pausa, leitura direta 206, 302, 200 ignorando Range, configuração de cache e leitura paralela, troca e ordem inversa com resposta atrasada após B tocar. Em pausa o controle remoto produziu 622000 e salvou 622000 na suíte principal. Os testes comprovam seleção de áudio, avanço de quadros e disponibilidade dos comandos verificados. Não demonstram a saída física de som, nem que houve ANR na TCL. A abertura do painel usa evento, a troca usa o controlador. A latência registrada inclui sincronização da bancada.

No JVM, `PlaybackRedirectTest.c17RefusedRangeAndTimeoutDoNotPoisonNextOpen` testou três aberturas na pilha HTTP com Range, 416, timeout de leitura reduzido apenas no cliente do teste e 206. A regressão de redirecionamento entre origens verifica a remoção de credenciais. A recuperação do 406 transitório foi mantida. Os caminhos de renovação de fonte, política de origem, cancelamento de leituras paralelas, cache, listeners e liberação não justificaram uma modificação global. A ausência de novas chamadas antigas e os callbacks tardios controlados não excluem todas as corridas possíveis. Reinstalação entre rodadas não mede a retomada do mesmo processo após encerramento forçado com o mesmo armazenamento. A seleção manual pela barra física e a passagem completa de episódio e perfil em aparelho real continuam fora da prova.

## ESPN e a janela móvel

O relato da C15 621ae843 perdeu 23,127 s de reserva em 30,083 s enquanto 1.803 quadros internos avançaram. A lista mudou, o player ficou 12,203 s em espera, voltou com 3,054 s de reserva e recebeu 1002 5,118 s depois. Só há 444 ms de observação após o novo quadro. Essa evidência não identifica a sequência necessária, o atraso de rede, a qualidade efetiva ou o limite de memória do aparelho.

O AAR local `lib-exoplayer-hls-release.aar` tem SHA-256 `826cbaddd86d9ff5165db4bbf7e0951490533351152bfff34e98e61b9b5f5119`. A inspeção de bytecode de HlsChunkSource e da integração mostrou que a próxima sequência pode estar antes da janela antes de existir um novo GET. `PlayerMediaSourceFactory` usa o caminho HLS adaptativo, separado da leitura progressiva paralela. `PlayerPlaybackNetworking` preserva TLS, DNS e redirecionamentos. `PlayerLoadErrorHandlingPolicy` deriva de DefaultLoadErrorHandlingPolicy(6), com regras próprias de timeout, espera do servidor e erros fatais. O controlador prioriza Desempenho com `NuvioExoPlayerPerformanceHelper`, depois o orçamento de `BitrateAwareLoadControl` quando personalizado e o padrão nos demais casos. O caminho de `LiveWindowPlaybackRecovery` continua na mesma fonte. Não se atribui ao binário modificado tudo o que faria um Media3 oficial.

### Rodadas curtas

[Dados por rodada](C17/windows.csv). Um único player observado, quatro segmentos de dois segundos com relógio visível, som sintético e janela móvel de oito segundos. Ordem C16/C17, C17/C16, C16/C17. A métrica principal é o intervalo sem reprodução após a partida, incluindo reabertura e sem somar duas vezes o buffering. Medido com mudanças de isPlaying, sujeito ao tempo de despacho de callbacks. O tempo do disparo até a amostra de retorno inclui espera enquanto ainda havia vídeo e não é usado como duração da interrupção.

| Par | Atraso C16 / C17 em ms | Perda C16 / C17 em ms | Primeiro quadro da recuperação C16 / C17 em ms |
|---|---:|---:|---:|
| 1 | 1814 / 1154 | 2426 / 2048 | 260 / 320 |
| 2 | 138 / 1467 | 2105 / 2500 | 435 / 438 |
| 3 | 360 / 219 | 2439 / 2426 | 409 / 391 |

Ruído pela mediana das três diferenças absolutas entre repetições da C16, 1454 ms no atraso e 321 ms na perda. Mediana das diferenças pareadas C16 menos C17, 141 ms e 13 ms. Pior interrupção da C17, 1467 e 2500 ms. Cada atraso simples manteve uma tentativa. Cada perda gerou 1002 real, uma recuperação rápida, duas tentativas totais e zero consultas de fonte. Nos 12 casos, sete amostras ativas em sete, com avanço de vídeo e buffers de áudio por mais de 30 s. O contador da sequência inicial da playlist não permite calcular o salto do conteúdo. O player informou TIME_UNSET para o atraso ao vivo. Não se computou ganho de tempo nem se selecionou mudança para dez novos pares.

Ao liberar N=104 quando a lista ainda incluía N+1, ambas continuaram sem 1002. Em outra rodada, atraso, pequena reposição, retorno a READY e segunda dificuldade após aproximadamente cinco segundos resultaram em 1002 ao liberar com N+2. Interrupção acumulada de 1159 ms na C16 e 1071 ms na C17, seguida por mais de 30 s ativos. A programação não é a da ESPN.

### Hora real e entrega

[Comparação por modo](C17/live.csv). Janela de 45 s, cinco segmentos de 9 s, início solicitado a 27 s da borda. O estímulo de 12 s de atraso de cabeçalhos incidiu nos segmentos 107 e 505. A primeira referência é a reserva ao armar a injeção, não a reserva no instante posterior de chegada ao servidor.

| Medida | C16 | C17 |
|---|---:|---:|
| Duração medida em ms | 3670379 | 3670365 |
| Reserva ao armar e após uma hora em ms | 26708 / 34514 | 26974 / 34764 |
| PSS do processo nesses dois instantes em KiB | 380747 / 390059 | 380483 / 394034 |
| CPU consumida no intervalo amostrado em ms | 352666 | 430128 |
| Mínimo observado de reserva em ms | 8609 | 8862 |
| Bytes em cargas concluídas ou canceladas observadas | 187465800 | 187926024 |
| Vídeo renderizado / descartado | 54476 / 0 | 54472 / 0 |
| Buffers de áudio internos | 171977 | 171965 |
| Tarefas acompanhadas ao final / interrupções por hora | 0 / 0 | 0 / 0 |

Somente uma rodada longa por edição, em runners distintos. A diferença de CPU de cerca de 22% merece nova coleta no mesmo aparelho. Nenhuma inferência de equivalência de custo, vazamento ou melhoria a partir desse par. PSS inclui a instrumentação e o servidor. Não se soma ao alocador do player. A amostragem central a cada 30 s não cobre todos os picos. A contagem de tarefas começa com o player aquecido e a de bytes não equivale a tráfego total de rede. O relógio do servidor é monotônico. Os eventos de início do Media3 e recepção do servidor mostram as duas etapas, sem supor que o número de uma tarefa seja a sequência HLS.

### Variações isoladas

| Estímulo | Interrupção C16 / C17 em ms | Leitura |
|---|---:|---|
| Origem saudável e pressão limitada de 8 MiB | 0 / 0 em ambos | Sem prova de ociosidade indevida. Não equivale à pressão da TV. |
| Cabeçalhos 12 s, áudio separado 12 s | 0 / 0 em ambos | Atrasar somente a faixa de áudio também consumiu reserva. |
| Corpo interrompido | 0 / 0 | Erro de carga observado nas duas edições. Na C17 houve retomada do byte 230112. |
| Corpo lento contínuo, uma faixa | 0 / 0 | Três respostas limitadas a 33000 bytes/s. |
| Só playlist congelada por 24 s | 0 / 0 | Reserva mínima amostrada de 2611 / 1060 ms. O congelamento prolongado da suíte principal esgotou o orçamento como previsto. |
| Duas variantes, queda breve, inferido e declarado | 0 / 0 | Um segmento limitado a 85000 bytes/s. |
| Queda sustentada, inferido | 3221 / 3152 | Três segmentos limitados, 360p durante o ensaio, sem troca observada. |
| Queda sustentada, declarado | 3043 / 3288 | Mesma altura. O sinal da diferença muda. |

As duas variantes foram anunciadas e relatadas como suportadas. A entrega de três blocos de cerca de 1,39 MB por 16 s cada consumiu a reserva mais rápido que a reposição de 9 s de mídia por bloco. No HLS declarado da C17 as amostras brutas foram 689715, 689715 e 690187 bit/s. `SafeBandwidthMeter` repassa os eventos do delegado mas devolve no mínimo 25 Mbit/s no getter se o MIME inicial é HLS. Tanto a declaração quanto a extensão .m3u8 permitem essa detecção. O caminho identificado só depois da criação do medidor não adquire o piso retroativamente. A estimativa baixa não bastou para mudar a altura observada. Remover o piso poderia reduzir a qualidade ou provocar oscilação. A comparação é de entradas e saídas observadas, sem um segundo player modificado para forçar a versão sem piso. Não há ganho comprovado para integrar.

Não houve timeout de segmento útil demonstrado, portanto não se reduziu a espera de 750 ms para 250 ms. Não houve indicação isolada de que a regra de carga impediu o próximo pedido disponível com servidor saudável. Sem troca de perfil de buffer, aumento de memória, aumento de paralelismo, sondagem ou alteração por provedor. O ensaio de corpo interrompido mede erro e leitura retomada, não um timeout. O congelamento artificial separa playlist e mídia, mas não mede todas as etapas internas de validação por faixa no AAR. O servidor não forneceu chave criptográfica nesta série de ensaios. Não houve experimento de desempenho incorporado ou removido do APK.

## Diagnóstico e regressões

O painel Tentativas mantém três tentativas por perfil, até 40 eventos por tentativa e validade de 15 min após o fechamento. Registra origem de comando, ajuste, intenção de pausa, geração, identificadores, posição e desfecho. A primeira falha do player ou da carga permanece visível no limite. Range e Content-Range só aparecem como intervalos numéricos em respostas selecionadas. O tempo desde o erro anterior da mesma carga não é a espera exata da política. Um novo GET, uma nova tarefa e outra tentativa de reprodução são unidades diferentes.

Ao vivo agora amostra cruzamentos de 15 e 5 s e associa carga, idade, bytes observados quando disponíveis, última mídia concluída, janela aplicada e estado de carregamento. O evento de término distingue observação inferior a 30 s após o primeiro quadro de simples tempo transcorrido. O avanço exige os contadores e amostras. Não há observador por quadro, registro de URL ou leitura periódica extra do transporte. As tarefas são limitadas a 16 no diagnóstico. Valores desconhecidos não equivalem a zero. Os painéis compartilham identificadores de sessão e tentativa e referência monotônica. O texto preserva as opções de tamanho, leitura, técnico, Ajuda, páginas e troca de tentativa.

A grade em quatro estados de disponibilidade registrou zero novas consultas, sondagens, tentativas, transições a ocioso ou reconstruções. A suíte verificou a visita em Recentes, Favoritos e filtros, com 108 fontes, 105 correspondências e 100 na página. Cobriu ainda pausa, cancelamento de prévia, HLS sob demanda, troca 320×180 para 640×360, HLS para MP4, seleção atrasada descartada, áudio e dados de legendas. [Capturas e contadores](C17/ui/). A leitura de linha extensa chegou à última página e retornou à primeira com teclas de controle. O JVM verificou, entre outros, isolamento do progresso por perfil, migrações e recuperação dos dados locais. Não se fez login em serviço pessoal. A validação do backend público não substitui uma autenticação real.

## Resultados e rastreabilidade

| Execução | Aprovados | Ignorados | Falhos ou inconclusivos no resultado final |
|---|---:|---:|---:|
| [FullDebug](C17/debug.xml) | 3955 | 1 | 0 |
| [FullRelease dirigida](C17/release.xml) | 407 | 0 | 0 |
| API 36 principal | 42 | 0 | 0 |
| VOD pareado | 15 + 15 | 0 | 0 |
| Janela curta em três pares por cenário | 12 | 0 | 0 |
| Limite da janela e segunda dificuldade | 4 | 0 | 0 |
| Estresse | 11 + 11 | 0 | 0 |
| Hora real | 1 + 1 | 0 | 0 |
| Piloto C16 separado | 9 | 0 | 0 |

[XML Android consolidado](C17/android.xml). São 112 execuções finais, 58 métodos distintos, mais nove execuções piloto. As 26 anteriores da suíte principal e os dois métodos dos pares estão presentes. O crescimento da principal corresponde a 15 ensaios VOD e um leitor de texto longo. Os cinco JVM novos, dois de evidência, dois de progresso e um de transporte, entram pelo filtro `*Playback*` também na FullRelease. As contagens anteriores eram 3950 mais um ignorado e 402. Os XML históricos da C16 publicados no projeto contêm uma seleção de nomes. Todos esses nomes reaparecem. A única exclusão FullDebug continua sendo o teste externo de frame rate com URL real. A primeira tentativa do job stress16 parou com 429 do Maven Central para Gson antes dos testes. [Reexecução isolada](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49037016163/job/150857381449) aprovada no mesmo SHA, artefato 16647458664. A mídia de teste foi regenerada, incluindo diferenças de codificação na faixa baixa desse job. Não se atribui significado a pequenas diferenças de tempo ou de tamanho entre essas rodadas. As inferências de causa no aparelho e as de ganho de desempenho continuam inconclusivas apesar dos testes funcionais aprovados.

## Distribuição verificada

- [Assinatura](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49047182037) no ref protegido `tcl-signing-v3`, SHA `f743d3c7edfecdf53a0faee33d4232cdd5189532`, ambiente `tcl-p755-signing`. Ambos os atores confirmados como proprietário. [Upload](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49047260021), blob do manifesto `5e3c38901451227d632ab0fa8f6f4718f0c12abe`.
- Aplicação `com.nuvioplus.tv.tclp755`, versão `1.2.0-beta.4-tcl-c17`, código 1102. FullRelease minificado, ARM32 armeabi-v7a, 28 ELF32 ARM. Verificações de configuração pública e TMDB concluídas, sem permissão de instalação do atualizador. Sem fixtures C17 no APK. `verify_tcl_arm32.py`, `aapt2 dump badging`, `zipalign -c -P 16 4`, `apksigner verify --verbose --print-certs` e revisão em META-INF conferidos.
- SHA-256 unsigned `2277a1b43bef0413e5e6547be69cc9e6bb171e8b8f946bb25039c4b138054faa`. Artefato 16644631502 expira em 19/12/2026 às 23:19:51 UTC. Assinado 16647399307 expira em 20/12/2026 às 00:43:44 UTC. O link público usa a pré-release, independente desses prazos.
- [Pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-17) 479968630, único [APK](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-17/NuvioTV-Plus-TCL-P755-Candidato-17.apk) 872407500. Publicado em 13/12/2026 às 00:44:52 UTC. O download anônimo foi revalidado e comparado byte a byte com o assinado, 72.397.297 bytes. SHA-256 `a7a93be87b0c97f886ce12370b8faddfdca9e7df2f8d28435e8a290fc7a5eb44`.
- Certificado SHA-256 `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d`, igual ao da C16 de SHA-256 `42fdae07607aa9cf7cdf7e6defac9b8b403b8ef6363ad83df3f3c5af8e35a26b`. Mesmo pacote, versão anterior 1101. Compatibilidade documental e binária conferida. Não havia alvo ARM32 compatível para instalar sobre a C16.

## Verificação na TCL sem computador

Atualizar sobre a C16 sem apagar dados. Conferir login, favoritos e preferências. Em O Mentalista T4E7 pelo FênixPlus, anotar tecla e minuto, retroceder em toques curtos, conferir retomada, Voltar e troca de fonte. Se falhar, registrar os painéis antes de outra abertura ou parada forçada. Separar o controle BestCine via TorBox. Para ao vivo, anotar rede, perfil, fonte e qualidade. Assistir ESPN pelo BestCine por 75–90 min. Se possível comparar com SporTV pelo BestCine por cerca de três horas e ESPN pelo Fênixtv. Após uma travada, observar som, imagem e salto de programação por 30 s. Capturar Tentativas e depois Ao vivo em Ampliado e Técnico, ainda na mesma sessão.
