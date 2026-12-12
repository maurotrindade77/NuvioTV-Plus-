# NuvioTV Plus · TCL P755 · Candidato 16

## Base e decisão

- C15 instalada e controle de reprodução em `285569c0cc26d2b1d6ef518667b4e920d3b6156b`, código 1100. O APK da pré-release tem SHA-256 `39684c8930f14fee2ef4b5c029a62c5ce42bf471d2bd8461558aa2ffed8b6b6f`. A branch já continha o registro posterior `d0e0be4f92e690628cd11415fa47dad8d46b1441`, preservado.
- `d46f59a50` separa os registros e a confirmação da visita. `667efe2fc` identifica restauração e preserva o arquivo danificado. `9fa2befba` acrescenta diagnóstico passivo, comparação pareada e versão 1101.
- O controle foi compilado em árvore isolada com apenas o arquivo de teste ProductionPlaybackRecoveryTest.kt da candidata. O código principal e o Gradle da C15 foram conferidos com git diff. Não houve intervenção na TV do proprietário.

## Favoritos e Recentes

| Lista | Leitura, escrita, exclusão e concorrência oficiais | Decisão |
|---|---|---|
| Favoritos | Sem contrato confirmado para canal por origem e perfil, remoções versionadas ou repetição de operações | Somente nesta TV. Estrela com OK longo e filtro de add-on locais. |
| Recentes | Sem contrato confirmado para visita, referência de tempo e retenção por origem | Somente nesta TV. Sem transmissão de histórico ou fila de envio. |

O cliente público de login aponta para [api.nuvio.tv](https://api.nuvio.tv/.well-known/nuvio). A descoberta consultada anunciou autenticação por e-mail e senha, login de TV e Watch Party. Isso não exclui recursos privados. Não havia contas descartáveis autorizadas, prova de isolamento por linha ou identidade compartilhada de canal entre instalações. Não foram feitos envios experimentais ao serviço oficial.

No [esquema público de referência](https://github.com/NuvioMedia/self-host/tree/30f156807ae77b2aec80b091b0d513841a25ab91/database/migrations), sync_pull_profiles permite identificar o perfil por id, user_id e profile_index. A Biblioteca não distingue a origem na chave de conteúdo e tipo por dono e perfil. A atualização de preferências pode substituir o documento mesmo com verificação de revisão. ProfileSettingsSyncService continua exportando apenas os recursos anteriores. Uma gravação antiga de preferências não recebe campos destas listas. Compatibilidade por separação de armazenamento e inspeção de código, sem sessão cruzada real com o serviço. O esquema auto-hospedado não certifica a implantação oficial.

### Uso e segurança da migração

Em **TV ao vivo → Favoritos** ou **Recentes**, confira o perfil e, se aparecer **Importar listas anteriores**, confirme apenas se as duas listas são suas. A C15 salvava o número do perfil, insuficiente para provar a titularidade. A confirmação mescla edições locais e marca a importação em uma transação no DataStore. Cancelar mantém o legado isolado. Uma nova instalação ou uma lista válida vazia dispensa confirmação. Dados indecifráveis, esquema desconhecido e cópia recuperada têm tratamento próprio. Uma cópia anterior pode não conter as mudanças mais recentes. Saída da conta limpa também as cópias locais. Não use logout como etapa de atualização.

LiveTvScope vincula o arquivo por índice a um espaço local por serviço e usuário, separado do visitante. Usa também o dono e o identificador do perfil quando ambos vêm da leitura de perfis. Mudança de geração invalida respostas e escritas antigas. Sem confirmação remota pode haver dados locais ainda sem vínculo. Quando o perfil é confirmado, a incorporação desses dados exige consentimento. A lista não é compartilhada pelo fato de os add-ons serem compartilhados. A origem atual é um resumo local do endereço completo. Mudança de configuração pode deixar o cartão indisponível em Todos até restaurar a origem exata. Não há correspondência automática por nome. A validação recusa padrões de endereço, credenciais, IP, caracteres de controle e campos excessivos. O resumo local não é uma identidade portátil.

Recentes usa confirmação de reprodução e origem da visita. A volta automática A → B → A não favorece A uma segunda vez. Nova abertura cria outra visita. A referência inicial usa o relógio de rede já disponível no Android 13 ou superior, quando acessível, ou o relógio local, com progresso monotônico no processo. Um relógio incorreto sem referência de rede ainda limita a precisão entre reinícios. Datas futuras perdem prioridade na leitura. A ordenação desempata por chave antes de limitar a dez por origem e dez no conjunto. O player não aguarda disco ou serviço de listas.

### Dependência para habilitar a nuvem

O mantenedor precisa oferecer uma extensão isolada, documentada e autorizada por serviço, dono efetivo, UUID ou geração de perfil e referência opaca da instalação do add-on, tipo e ID. A cada leitura e gravação deve verificar o dono e o perfil no servidor, inclusive quando o perfil for recriado. Exigir escopo por função e por linha, leitura paginada com revisão e reconstrução de cursor sem apagar alterações locais.

1. Em Favoritos, aceitar estado explícito, ID idempotente e revisão de base por canal. Recusar reutilização divergente do ID, fazer remoção concorrente prevalecer e conservar revisão de exclusão. Só reincluir após observar a remoção.
2. Em Recentes, usar ID da visita, instante confirmado confiável, desempate estável e conciliação anterior ao corte. Oferecer opção local e confirmação separada para envio de histórico anterior.
3. Só então habilitar fila transacional por contexto, confirmação por operação, releitura após conflito e atualização limitada ao abrir, reconectar ou retomar. Permitir cancelar ou sair offline. Testar duas instalações, dois perfis, conta de controle, cliente anterior e revogação. A simulação automatizada não é autorização do serviço nem prova de replicação nas TVs.

## Incidente ESPN · BestCine

Na sessão de campo `621ae843` houve um incidente. A reserva caiu 23.127 ms em 30.083 ms com 1.803 quadros de avanço. A pausa durou 12.203 ms e o erro 1002 ocorreu 5.118 ms após READY. Houve quadro na segunda tentativa em cerca de 930 ms e saída 444 ms depois. A continuidade de imagem e som é inconclusiva. Os dois 307 seguidos de 200 nas aberturas não determinam o HTTP do erro. A falta de uma sequência no recorte não prova perda do segmento.

O Gradle usa o AAR HLS local, SHA-256 `826cbaddd86d9ff5165db4bbf7e0951490533351152bfff34e98e61b9b5f5119` nas duas árvores. A inspeção de HlsChunkSource com javap -c -p mostra a comparação da próxima sequência com o início da janela e BehindLiveWindowException antes da requisição, nos offsets 447–469. A duração depende da playlist aplicada. O diagnóstico da C16 passa a registrar sua duração quando conhecida, o último segmento HLS concluído e a idade e o tipo da carga mais antiga entre até 16 cargas acompanhadas por tentativa. Dados desconhecidos permanecem explícitos. Não há sonda nova, log por quadro ou inferência do HTTP por proximidade.

Preservados seekToDefaultPosition e prepare, o prazo de preparo de 30 s cancelado em READY, as duas tentativas rápidas e as três após espera, com avaliação de progresso estável de 12 s no modo contínuo aplicável. Não foram alterados buffers, DNS, TLS, política HTTP, motores ou classificação experimental de MP4. A versão amplia a capacidade de investigar a queda de reserva. Não há atribuição de causa ao provedor, à TV, à rede ou ao DNS.

## Validação e limites

O código da candidata está em [a863ec98b9a2fc1d3d25e894f76437e44880b9ee](https://github.com/maurotrindade77/NuvioTV-Plus-/tree/a863ec98b9a2fc1d3d25e894f76437e44880b9ee). Após 9fa2befba foram ajustados os testes, a coleta e o relógio dos acessores auxiliares de listas.

### Execuções anteriores e revalidação

- [Primeira execução Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49004914798) em 9fa2befba com 25/26. A asserção da linha 422 encontrou sessão diferente na saída após atraso de mídia. O DataStore pode emitir a sessão anterior enquanto a gravação de saída ainda está em andamento. O teste aceitava qualquer sessão encerrada que contivesse pausa, inclusive a anterior de playlist congelada. Em 9cad75a92 passou a aguardar a identidade correta no mesmo prazo, mantendo as asserções e verificando também o histórico. O [build inicial](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49004917660) encontrou HTTP 429 do Maven Central ao buscar Gson e teve sucesso na repetição. Esse APK não foi assinado.
- Uma repetição local de FullDebug em 9cad75a92 falhou em 1/48. A finalização da corrotina de leitura ainda acessava Main após o reset do dispatcher de teste. A [execução intermediária](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49007055878) foi cancelada antes de substituí-la. Em e8ce2d899 o teste aguarda o perfil e o fim dos leitores com cancelAndJoin. Três repetições da classe passaram antes da execução conjunta.

- [Segunda rodada Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49007234892) em e8ce2d899 com 24/26. Passaram a correlação de sessão e a última página dos leitores em todos os estilos e tamanhos. Um teste recebeu a mesma visita com horário zero e depois com horário positivo. O auxiliar LiveTvLists.read comparava o instante de rede da gravação ao relógio de parede, podendo classificar o registro como futuro. Foi alinhado ao liveTime já usado no caminho da interface e da gravação. No teste da grade houve também um timeout de 5 s sem identificação inequívoca da operação. A espera da persistência no emulador agora é separada, identificada e limitada a 12 s, com asserção adicional de horário positivo e registro da duração real. A espera é apenas da bancada. Os pares têm coleta independente, com falha de qualquer teste ainda bloqueando a entrega.

### Cloud local, sem emulador local

O comando `./gradlew --max-workers=2 -Pdebuggable=true -PtclUnsignedRelease=true :app:compileFullDebugAndroidTestKotlin :app:testFullDebugUnitTest --rerun --tests '*Live*Playback*' --tests '*PlaybackAttemptHistoryTest' :app:testFullReleaseUnitTest --rerun --tests '*Live*Playback*' --tests '*PlaybackAttemptHistoryTest'` aprovou 48 casos em cada variante. A compilação do teste de controle foi repetida na árvore C15. XML por classe e método, sem saídas de processo, em [FullDebug](C16/debug.xml) e [FullRelease](C16/release.xml).

| Classe | Por variante | Cobertura direta |
|---|---:|---|
| LiveListsPlaybackTest | 8 | Importação interrompida, estado inválido, restauração, perfil recriado, mesma origem reconfigurada, troca de conta, logout e escrita tardia, confirmação perdida, remoção concorrente e reinclusão |
| LocalLiveInteropPlaybackTest | 6 | Corrupção real de arquivo com recuperação da cópia e limpeza, escrita de ajuste antigo em armazenamento separado, 720 ordens de confirmações, 120 de visitas, falha após quadro e saída precoce |
| LiveTvPlaybackTest | 6 | Cancelamento, categoria e paginação, identidade de origem, confirmação, cortes por origem e conjunto, paginação de texto |
| LivePlaybackTraceTest e LivePlaybackSessionsTest | 6 | Tentativas, carga antiga, retenção, áudio, encerramento e amostras limitadas |
| LiveWindowPlaybackRecoveryTest | 6 | Pausa, falha persistente, contagem direta de prepare em mock, limite por incidente, sessão substituída, prazo e nova reserva |
| LivePlaybackUiPolicyTest e PlaybackAttemptHistoryTest | 16 | Sinais Media3 e MPV, VOD, relógio, expiração e histórico |

Dois DataStores com arquivos independentes usam um serviço de teste em memória. A gravação local e a operação simulada ficam na mesma edição. O ensaio inclui reinício, repetição idempotente, recusa de ID divergente, leitura no outro cliente, remoção enquanto o primeiro está offline, resposta antiga, reinclusão e recusa por troca de usuário ou geração. As 720 ordens usam revisões simuladas na bancada e serialização de produção. As 120 usam o corte real com 13 canais de uma origem e dois de outra fora da união. Não são duas TVs conectadas à conta Nuvio. Falha após quadro e saída precoce usam política real, relógio de teste e player simulado. Não contam como erro 1002 espontâneo.

### Edição Multilaser TL042

A base remota 93ebc028a17f6356e2ef99c06d7546295a4d6cc0 não tinha a aba ou implementação equivalente. O pacote com.nuvioplus.tv.multilasertl042 e sua distribuição universal anterior são independentes. A edição publicada anteriormente não ganha a tela com a atualização da TCL.

A [adaptação do cliente](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/02a4d9d9a6f2e2c8bcbc348f5cf0b128932493ec), o [ajuste de teste](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/19a353688927baacc3bd634998e1f82ccefd2491) e o [alinhamento do relógio](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/7eb07a3daddb6826d0d066ec64dfaf547e2de262) permaneceram na branch nuviotv-tv-multilaser-tl042. Incluem navegação, catálogo, preferência pela origem na seleção explícita, registro da visita e os mesmos arquivos LiveTvLists.kt e LiveTvScope.kt, comparados byte a byte. Sem transplante de build, assinatura, buffers ou otimizações da TCL. [13 testes FullDebug locais](C16/tl042.xml) com `:app:testFullDebugUnitTest --tests '*LiveTvPlaybackTest' --tests '*LiveListsPlaybackTest'`. Nenhum APK TL042 gerado ou publicado. Antes da distribuição verificar ro.product.cpu.abilist, ABI da instalação, certificado, instalação sobre a versão própria e navegação física.

### GitHub Actions no SHA da aplicação

- A [execução anterior em e8ce2d899](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49008303878) registrou falha na asserção de cache de HomeEnrichmentRepositoryBoundaryTest. Essa verificação passou três vezes isoladamente no ambiente local e passou na suíte final. Não houve mudança na tela inicial, no cache ou no teste. A origem da intermitência não foi determinada.
- [Build e testes JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49009630559) com 3.951 casos FullDebug, 3.950 aprovados, um ignorado, zero falhas ou erros. O agregado do workflow não informa o nome do ignorado. FullRelease dirigido com 402 aprovados em 402. O filtro de nome `*Playback*` abrange as duas classes novas de listas. Os XML locais acima confirmam os casos individualmente. O workflow validou o login público contra o cliente de referência, o TMDB diretamente no APK minificado e a ABI. Não foi feito login com conta pessoal.
- [Emulador Android TV API 36](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49009396341) em FullDebug x86_64, 1080p, SwiftShader, dois núcleos, 2.304 MiB e sem saída física de áudio. [XML consolidado](C16/android.xml) com 26 testes da suíte mais 12 execuções nos pares, sem falhas ou ignorados. O script valida também os sete PNG. A revisão da aplicação foi conferida para cada rodada.
- Na reprodução com grade, os modos sem serviço e com respostas de teste imediata, atrasada em 1.100 ms e HTTP 503 somaram zero consultas extras de fontes, sondagens extras, novas tentativas, transições a IDLE ou trocas de instância. O servidor de teste alimentou o estado da tela em paralelo. A persistência da visita foi observada em 13 ms nesse teste e em 10, 3 e 4 ms nas leituras do caso de renovação. O teste confirma a mesma visita após aviso e renovação. Não há medidor direto de toda chamada prepare no APK. Contagem direta só nos testes com mock.
- A playlist congelada esgotou duas recuperações rápidas e três após espera, inclusive após recriação. Reset de sequência teve uma recuperação rápida. Segmento 503 permaneceu na tentativa. Ambos sem consulta extra ao add-on. Testados VOD, troca explícita de HLS para MP4, descontinuidade de 320×180 para 640×360, fontes, filtros, legendas, episódios, avaliações e painel DNS. As respostas, origens e dados do emulador são sintéticos.
- Com controle simulado e ações semânticas, testados foco e remoção em Favoritos, escolha de origem em Recentes, OK e navegação até a última página dos dois painéis nos três tamanhos, nos estilos Leitura e Técnico. A ajuda, a retenção de estilo, a troca de sessão e a redução de altura também foram exercitadas. Ações de pressão longa em teste usaram semântica de clique longo. As duas disposições completas do menu principal, Voltar e rolagem com add-ons reais, o diálogo de importação no controle físico e a interação prolongada ainda precisam de campo.

[![Favoritos](C16/favorites.png)](C16/favorites.png)
[![Recentes do BestCine](C16/recent.png)](C16/recent.png)
[![Diagnóstico ao vivo em Ampliado e Técnico](C16/live.png)](C16/live.png)
[![Diagnóstico de tentativas em Ampliado e Técnico](C16/attempt.png)](C16/attempt.png)

### Comparação HLS por rodada

Mesmo emulador, servidor novo por caso, uma variante, quatro segmentos MPEG-TS de 2 s com som e imagem, janela de 8 s. No atraso simples a resposta do próximo segmento demorou 6 s. Na perda, o servidor reteve o segmento 104 até anunciar 106 como primeiro disponível. Houve mídia válida após a reabertura. A ordem foi invertida no segundo par. Cada linha registra um ensaio. Tempos e posições em ms. Quadro, READY, reprodução ativa e primeiro avanço do relógio de áudio contam desde o início da tentativa mais recente. No atraso simples esses quatro marcos pertencem à abertura inicial. A pausa é o intervalo de rebuffer registrado, sem incluir toda a espera pelo segmento. As posições são relativas à janela móvel. Valores negativos foram mantidos conforme o player.

| Rodada | Versão | Estímulo | Pausa | Quadro | READY | Ativo | Áudio | Observação | Quadros | Buffers de áudio | Sequência | Posição |
|---|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---|---|
| 1 | C15 | Atraso | 53 | 1264 | 1801 | 1819 | 1859 | 30118 | 436 | 1296 | 105 → 120 | 1900 → 2014 |
| 1 | C15 | Perda | 1571 | 322 | 513 | 522 | 812 | 30135 | 434 | 1292 | 107 → 122 | 2168 → 2077 |
| 2 | C16 | Atraso | 460 | 925 | 1105 | 1173 | 1413 | 30115 | 436 | 1296 | 104 → 119 | -69 → 42 |
| 2 | C16 | Perda | 999 | 426 | 519 | 537 | 724 | 30114 | 433 | 1297 | 107 → 122 | 2606 → 2542 |
| 3 | C16 | Atraso | 1546 | 866 | 1276 | 1466 | 1490 | 30126 | 436 | 1296 | 105 → 120 | -191 → -71 |
| 3 | C16 | Perda | 1705 | 430 | 514 | 517 | 820 | 30150 | 437 | 1297 | 107 → 122 | 2216 → 2363 |
| 4 | C15 | Atraso | 320 | 713 | 834 | 840 | 1321 | 30110 | 437 | 1296 | 104 → 119 | -152 → -20 |
| 4 | C15 | Perda | 2184 | 343 | 479 | 549 | 594 | 30120 | 435 | 1292 | 107 → 122 | 2376 → 2396 |
| 5 | C15 | Atraso | 1050 | 752 | 639 | 646 | 1082 | 30114 | 437 | 1296 | 104 → 119 | -160 → -54 |
| 5 | C15 | Perda | 2163 | 426 | 458 | 469 | 907 | 30181 | 435 | 1296 | 107 → 122 | 2392 → 2361 |
| 6 | C16 | Atraso | 769 | 781 | 713 | 718 | 1282 | 30111 | 436 | 1297 | 104 → 119 | -180 → -124 |
| 6 | C16 | Perda | 1951 | 362 | 631 | 670 | 1109 | 30130 | 433 | 1297 | 107 → 122 | 2475 → 2343 |

Nos seis atrasos houve uma tentativa e nenhuma recuperação rápida. Nas seis perdas de janela, o player gerou 1002 real e fez uma única recuperação rápida, totalizando duas tentativas. Todos os casos tiveram sete de sete amostras ativas, nenhuma mudança de instância observada e zero consultas ao add-on. Os segmentos avançaram 15 sequências em aproximadamente 30 s, com avanço líquido de quadros e buffers de áudio. O relógio de áudio é o primeiro avanço sinalizado e o contador de saída do decodificador é uma segunda medida. Nenhum dos dois garante som audível, sincronia física ou continuidade em cada instante entre amostras.

Nas perdas, o primeiro quadro da nova tentativa ficou entre 322 e 426 ms na C15 e entre 362 e 430 ms na C16. O player devolveu TIME_UNSET para o offset ao vivo. Os dados não permitem quantificar o salto absoluto de programação nem afirmar ganho de latência. A amostra de três pares por cenário sustenta a preservação da estratégia da C15. A simulação reproduziu o mecanismo de perda de janela e a retomada. Não reproduziu a origem da queda anterior da reserva da ESPN nem comprovou uma correção do incidente físico.

## Distribuição

[APK avulso](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-16/NuvioTV-Plus-TCL-P755-Candidato-16.apk) · [Pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-16) · [Assinatura](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49012897629) · [Upload](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/49012994172)

| Verificação | Evidência |
|---|---|
| Revisão do build, tag leve e revisão embutida | `a863ec98b9a2fc1d3d25e894f76437e44880b9ee` |
| Identidade | FullRelease minificado, `com.nuvioplus.tv.tclp755`, `1.2.0-beta.4-tcl-c16`, código 1101 |
| Arquitetura e tamanho | Somente armeabi-v7a, 28 binários ELF32 ARM, 72.397.297 bytes |
| SHA-256 unsigned | `de360e09b9ea43379a03f788e54069d843d64193fa3a00601f4ec4dd109e2d2a` |
| SHA-256 publicado | `42fdae07607aa9cf7cdf7e6defac9b8b403b8ef6363ad83df3f3c5af8e35a26b` |
| SHA-256 do certificado | `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d` |
| Assinador | tcl-signing-v3 em `f743d3c7edfecdf53a0faee33d4232cdd5189532`, ambiente tcl-p755-signing, ambos os atores maurotrindade77 |
| Artefatos intermediários | Unsigned 16633021916 expira em 19/12/2026 às 18h54min16s UTC. Assinado 16632887828 expira em 19/12/2026 às 18h55min28s UTC. O anexo da pré-release é independente. |
| Manifesto | Blob `ef17d723ba7b1d19c42fcc7d7a786ebbf474d3aa`, release 479743385, um APK carregado, digest e tamanho conferidos |

O rascunho foi relido após a criação antes de enviar o manifesto. O download público sem autenticação foi comparado byte a byte com o artefato do assinador. Foram repetidas as verificações de revisão, hash, pacote e versão com aapt2, zipalign em modo de verificação, apksigner com um assinante e esquemas v2 e v3 e verify_tcl_arm32.py. A permissão REQUEST_INSTALL_PACKAGES não está presente e o atualizador permanece removido. A C15 tem o mesmo pacote e certificado e código 1100. Compatibilidade conferida pelos arquivos, sem ensaio físico de instalação sobre a versão anterior.

## Roteiro de campo

1. Atualizar diretamente sobre a C15 sem remover o aplicativo ou limpar dados. Conferir login, perfis, add-ons, ajustes, Biblioteca e VOD. No perfil correto conferir a importação em TV ao vivo. Verificar estrelas com OK longo, abertura com OK, Voltar, orientação do foco, categorias, filtros, rolagem, selo Assistindo e ambos os diagnósticos.
2. Conferir a independência de SporTV do BestCine e do Fênixtv em Todos e em cada filtro, trocar perfil e reiniciar a TV. A replicação sala/quarto não está habilitada. Só ensaiar remoção inversa offline e reentrada após validação do serviço e distribuição compatível do cliente para o quarto.
3. Testar ESPN pelo BestCine por 75 a 90 minutos, SporTV pelo BestCine por cerca de três horas e um controle pelo Fênixtv. Registrar fonte, qualidade, ajustes, rede e ações do controle. Se houver pausa, acompanhar imagem e som por pelo menos 30 s após a volta e capturar ambos os diagnósticos da mesma sessão em Ampliado + Técnico antes de outro teste. O histórico das tentativas expira 15 minutos após o encerramento e o histórico ao vivo local conserva até três sessões por perfil.
