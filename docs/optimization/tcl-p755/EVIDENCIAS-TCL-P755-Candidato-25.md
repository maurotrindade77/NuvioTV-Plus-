# NuvioTV Plus para TCL P755 • Candidato 25

**Pré-release FullRelease ARM32, 1.2.0-beta.4-tcl-c25** · [Baixar APK](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-25/NuvioTV-Plus-TCL-P755-Candidato-25.apk) · [Pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-25) · [Código](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/15b5a2ed375a53c57e42431166d5c1747e0976ef)

A candidata recuperou os quatro 404 transitórios em ambos os tipos de mídia testados no emulador, sem esgotar a reserva, avançar cenas deliberadamente ou reabrir o player. A C24 registrou quatro erros fatais nos cenários equivalentes. A pausa interrompeu a tentativa adicional. A indisponibilidade persistente permaneceu sem solução. A repetição em trocas entre janelas diferentes diminuiu nos dois cenários observados e ainda foi visível. A comprovação física na TCL P755 está pendente.

## Distribuição verificada

| Propriedade | Verificação |
|---|---|
| Branch e revisão | `nuviotv-tv-p755` · `15b5a2ed375a53c57e42431166d5c1747e0976ef` |
| Pacote e atualização | `com.nuvioplus.tv.tclp755` · C24 1109 → C25 1110 |
| Variante | FullRelease · apenas armeabi-v7a · API mínima 24 · alvo 36 |
| APK | 72.622.577 bytes · assinatura v2 e v3 · alinhamento verificado |
| SHA-256 do APK | `6f86a793608b32d5452ce2fe570f3180ec522304e0e4af5c13bde781166c720e` |
| SHA-256 do certificado | `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d` |
| Caminho do binário | [Build](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50673365570) · [assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50676032641) · [anexo](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50676110594) |

O certificado coincide com o do [APK C24](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-24). As 28 bibliotecas ELF32 ARM são idênticas. Todas as 1.100 entradas de conteúdo conferem antes e depois da assinatura. O arquivo baixado do rascunho e o arquivo baixado da distribuição pública são idênticos ao artefato assinado.

**Instalação.** Use a opção de atualizar a C24 instalada. Se o sistema recusar, preserve a instalação e os dados atuais. O APK não exige remoção da versão anterior.

## Testes JVM da revisão publicada

| Suíte | Aprovados | Ignorados | Falhas ou erros |
|---|---:|---:|---:|
| FullDebug completa | 4.063 | 1 | 0 |
| FullRelease selecionada | 537 | 0 | 0 |

Conferi as 557 classes de teste Debug e as 90 Release entre [Actions](C25/dados/jvm-actions.csv) e as execuções locais [Debug](C25/dados/regressao-Debug.csv) e [Release](C25/dados/regressao-Release.csv). Os 14 testes de reparo e transferência de janela passaram em ambas. Outro teste Debug, que depende de um endereço de MP4 externo, foi ignorado. As variantes compartilham casos e os números não devem ser somados como experimentos independentes.

## Emulador Android TV API 36

[GitHub Actions, 10 trabalhos aprovados](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50673377763). O teste FullDebug x86_64 usa a implementação de cada versão, mídia sintética idêntica comprovada por SHA-256 e a mesma instrumentação nas duas árvores. O controle usa `3e5788fae`, a C25 usa `15b5a2ed3`. O teste lê periodicamente os marcadores da superfície de vídeo via PixelCopy. Os contadores de áudio e vídeo indicam atividade no decodificador. A saída física não foi capturada.

### 404 transitório

| Cenário | Reserva ao receber 404 na C25 | Até novo GET C25 | Até reposição C25 | Até reposição C24 | Amostras do trecho na C25 |
|---|---:|---:|---:|---:|---:|
| Ao vivo 1 | 14.589 ms | 763 ms | 1.314 ms | 28.407 ms | 105 |
| Ao vivo 2 | 22.280 ms | 794 ms | 926 ms | Sem reposição observada | 109 |
| Filme | 49.650 ms | 760 ms | 1.033 ms | 54.810 ms | 110 |
| Série | 49.629 ms | 789 ms | 1.024 ms | 56.139 ms | 111 |

Os tempos contam a partir do registro do 404 no servidor de teste. Reposição é a primeira amostra em reprodução com mais de 7 s adicionais de reserva em relação ao erro. O valor é um critério de medição. O player não usa esse limiar para saltar ou carregar. O emulador lê a reserva periodicamente. O momento de injeção e a sequência afetada variam com a execução, especialmente ao vivo. Os intervalos de reposição não correspondem à duração das interrupções percebidas.

- A C24 teve quatro erros fatais e quatro mudanças de tentativa. A C25 teve zero em ambos os indicadores, com avanço dos contadores de som e imagem. Os trechos foram amostrados em 1920 × 1080. A maior diferença absoluta entre o avanço das imagens e o tempo entre leituras foi de 84 ms nos intervalos de interesse na C25. Isso não demonstra que cada quadro foi exibido.
- No segundo erro ao vivo da C24, a última amostra antes da troca marcava 7.192 e a seguinte 7.560. A mídia avançou 15.349 ms em 2.906 ms de relógio. Nenhuma amostra desse trecho foi lida. A nova tentativa começou no fim da medição. A C25 teve 109 amostras no segundo trecho correspondente do seu ensaio, sem reabrir o player.
- [Medições de continuidade](C25/dados/continuidade.csv), [pedidos por evento](C25/dados/requisicoes.csv), [resultados individuais](C25/dados/emulador.csv) e [eventos selecionados](C25/dados/eventos.csv). As janelas de análise de imagem vão do registro do 404 até a reserva inicial mais 15,5 s. A coluna `faults` conta amostras visuais indisponíveis ou inválidas. Não é uma contagem de quadros perdidos.

### Pausa e indisponibilidade persistente

A pausa na C25 ocorreu 107 ms após o 404. A reprodução continuou pausada e nenhum GET de segmento adicional chegou ao servidor nos cerca de 6,5 s seguintes. O carregador registrou o erro original. A C24 também permaneceu pausada. Esta etapa não cobre uma retomada tardia nem todas as corridas de ciclo de vida.

Na indisponibilidade persistente, o GET extra da C25 começou em 761 ms e também recebeu 404. As duas versões chegaram ao erro 2004 com reserva zero. No ensaio final de aproximadamente 66 s, a C25 teve três fatais e duas mudanças de tentativa, contra dois fatais e uma mudança na C24. A primeira falha fatal ocorreu em 46,862 s na C25 e 65,334 s na C24, deixando cerca de 21 e 4 s de observação posteriores, respectivamente. As reservas iniciais eram 14,725 e 21,521 s. Contando somente os primeiros 3,7 s após o primeiro fatal, ambas chegaram a dois fatais e uma mudança. Na [rodada anterior com reservas comparáveis](C25/dados/intermediaria/eventos.csv), ambas chegaram a três fatais. O custo confirmado da tentativa local é um pedido adicional por 404 elegível que persiste. A C25 registrou ainda dois pedidos próximos durante a reabertura sem reserva, fora do reparo local. Não há evidência de benefício para 404 persistente. Não se pode descartar custo adicional nas reaberturas reais.

### Troca manual de fonte

| Caso sintético | Recuo entre marcadores na C24 | Recuo na C25 |
|---|---:|---:|
| Acompanhando o ponto ao vivo | 70,904 s | 41,875 s |
| Após busca deliberada | 33,992 s | 6,215 s |

As [transições visuais](C25/dados/transicoes.csv) usam a última leitura da tentativa anterior e a primeira da nova, a 24.000/1.001 quadros por segundo. A busca solicitada pelo teste é separada da troca posterior. A C25 converteu a posição solicitada de 15,298 s para 105,388 s. Ambas deixam 44,762 s até o fim das respectivas janelas de 60,060 e 150,150 s. Os fins publicados não coincidiam. A transferência de atraso reduziu a repetição nesse par de fontes, sem eliminá-la. Uma única execução por cenário e revisão não permite generalizar percentuais para canais reais.

### Atualização sobre a C24

As [24 etapas de migração](C25/dados/atualizacao.csv) cobriram três modos HTTP, duas configurações de medição e DNS e três perfis sintéticos por cenário. Foram verificadas carga inicial, instalação com substituição, reabertura e reinicialização do emulador. As seis combinações preservaram favoritos, recentes, progresso, configurações de buffer, controles, registros de diagnóstico e permissões. Trata-se de atualização FullDebug no Android TV virtual. A compatibilidade do FullRelease ARM32 foi conferida no pacote e no certificado, sem instalar na TV do usuário.

## Escopo da correção

A C25 trata uma condição em que a origem pode voltar a servir um segmento antes do esgotamento da reserva. No [histórico físico da C23 R2](C24/sport-campo.csv), SporTV pelo BestCine, os dois 404 ocorreram com 14.637 e 14.636 ms de reserva. Os erros 2004 vieram 14.577 e 14.583 ms depois, com novo quadro 6.687 e 6.448 ms após cada erro. Não há amostra da resposta a um segundo pedido naquele instante. O servidor, a disponibilidade posterior dos arquivos e os cabeçalhos dos 404 reais permanecem desconhecidos. Uma perda de conexão, uma janela expirada e uma resposta HTTP do servidor são ocorrências diferentes.

### Carregamento HLS e cancelamento

- A TV Full consulta a playlist e o player na thread de aplicação após o 404. O carregador aguarda fora dessa thread. A oportunidade exige GET integral direto, segmento único, publicado, de uma só variante, sem criptografia, sem mapa de inicialização, sem partes, sem intervalo de bytes e sem lacuna declarada. Exige `Cache-Control: no-store`, sem `Age` nem `Retry-After`. Fontes com cabeçalhos desconhecidos, múltiplas variantes ou trilhas externas HLS continuam com a política anterior.
- Exige reprodução ativa, ao menos duas cargas recentes concluídas, a identidade da sessão e do segmento ainda válida e tempo suficiente. Usa o menor valor entre a reserva total e a distância até a posição carregada, ajustado pela velocidade e descontado de 1,5 s. Limita a validade ao vivo a duas durações alvo desde a aplicação da playlist e protege a borda de expiração. Limita a janela VOD a 30 s.
- Faz no máximo um GET adicional dentro da abertura do mesmo recurso, antes de entregar dados ao extrator. Espera 750 ms e confere as condições novamente. Usa como estimativa a maior das últimas cinco durações de carga disponíveis, com piso de 500 ms, excluindo a carga que já contém o tempo de recuperação. O prazo adicional inclui a leitura e fica limitado a três vezes a estimativa, entre 3 e 10 s, sempre dentro do tempo disponível. Uma única recuperação ativa, intervalo mínimo de 10 s e memória de 64 pares de playlist e sequência por sessão limitam a pressão sobre a origem.
- Comandos, mudança de perfil, troca de rede, revogação, nova origem e mudanças incompatíveis da playlist podem invalidar a tentativa. O mecanismo acorda a espera e cancela a chamada em andamento. Houve uma falha de projeto no protótipo anterior à integração. Uma exceção de transporte genérica podia permitir outra carga pelo Media3. A C25 preserva o 404 original quando a recuperação falha ou é invalidada e respeita respostas 429 e 503 com `Retry-After`. O motor continua responsável pelo ciclo normal da reprodução. O limite por tentativa local não limita todas as requisições futuras do player.
- O caminho de sucesso do reparo não executa busca, troca de fonte ou reinicialização. Não altera o tamanho do buffer, os codecs, a seleção de qualidade ou as trilhas. A resposta é lida em fluxo. Bytes entregues antes de uma interrupção de corpo não podem ser desfeitos. Os eventos `hls_segment_404` registram decisão e tempo sem expor o endereço do segmento. Em `scheduled`, o valor representa a janela disponível. Em `received`, `cancelled` e `unavailable`, representa o tempo decorrido na tentativa.

### Troca de fonte ao vivo

Quando o usuário troca de fonte, uma posição relativa pode identificar outra cena se o início da janela mudou. A C25 só considera uma correspondência direta entre janelas HLS quando há recurso único compartilhado, vizinho compatível, duração e descontinuidade consistentes e, quando ambos existem, horários de programa compatíveis. A posição precisa estar na área segura da janela. O número de sequência isolado não identifica uma cena. Em janelas de durações diferentes sem correspondência, se o usuário acompanhava o ponto ao vivo e não há sinal de atraso deliberado, o destino mantém o ponto natural do player. Em uma janela contínua mais longa, o atraso deliberado é transferido pela distância ao fim da mídia publicada, quando há margem de pelo menos um segmento no destino. Na falta de uma posição segura nessa transferência, mantém-se o ponto natural do destino. Se a janela ficou menor e não há correspondência, permanece o caminho anterior. Não há avanço nem recuo de duração fixa. Esses critérios não garantem alinhamento entre provedores que reutilizam URLs ou servem edições diferentes.

### Laboratório local

Os [90 testes de regressão preliminares](C25/dados/preliminar/jvm-local.csv) passaram, incluindo 11 testes da C25. A primeira execução de desenvolvimento revelou um import ausente, interferência entre compilações simultâneas e um horário de teste sem milissegundos que o simulador de URI não processava. Corrigi o import e o dado de teste e repeti o build em série.

A [bancada](C25/lab/reproduzir.sh) executou [97 casos](C25/dados/http.csv) e uma [segunda rodada](C25/dados/repeticao.csv) independente da geração da mídia. Os resultados por caso, as contagens de pedidos, os bytes e os [marcadores](C25/dados/marcadores.csv) conferiram. Cada rodada usa um método JUnit parametrizado internamente. O cliente faz HTTP local. A reserva e as invalidações são controladas. O controle usa o mesmo cliente com a extensão desativada. A decisão em caso de erro vem de `HlsSampleStreamWrapper.onLoadError` real, com colaboradores simulados e carga considerada ativa. A coluna `fatal_carga` indica a decisão terminal do carregador naquela simulação. Só o teste Android observa o comportamento do player.

| Caso | Verificação na primeira rodada |
|---|---|
| Conteúdo saudável | 6/6 por caminho com um pedido e bytes idênticos |
| 404 transitório | 0/6 recuperados no controle e 6/6 na C25. Segundo pedido em 753–839 ms e leitura completa em 755–861 ms desde o início da medição. Na repetição, leitura em 757–768 ms |
| 404 persistente | 0/6 recuperados por caminho. Um pedido adicional por caso na C25 |
| Pausa, pausa e retorno, busca, perfil, saída, revogação e troca | 21/21 invalidações durante a espera impediram o segundo pedido |
| Invalidação durante o corpo | 3/3 interrompidos após o início da entrega. Nenhum terceiro pedido no ensaio |
| Reserva curta, cache, Age, Retry-After, lacuna, inicialização | 18/18 sem tentativa adicional |
| Playlist ao vivo | Expiração, nova URL e mudança de período barradas. Deslizamento com identidade preservada aceito |
| Corpo lento ou truncado | Dois casos interrompidos. Uma entrega mais lenta dentro do prazo foi aceita |
| HTTP 200 com outro trecho | As 12 trocas intencionais de conteúdo passaram pelo transporte. O decodificador externo mediu som e imagem com desvio de ±3.003 ms, mesmo com o PTS inicial correto |

Essas contraprovas limitam o alcance da solução. Um servidor que devolve a cena errada com HTTP 200, uma ausência duradoura ou uma URL vencida ainda podem causar interrupção, perda ou repetição. Não há detector de conteúdo em segundo plano na TV. O teste decodifica mídia sintética fora do aplicativo e não mede sincronismo real da saída HDMI ou dos alto-falantes. MP4 progressivo, DASH, MPV e outras rotas não HLS não recebem o novo GET.

## Contraprovas que mudaram a candidata

1. A [primeira rodada](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50665997083) não iniciou os dois testes de reprodução. A classe usava o relógio do Android e chamava uma espera que exige a regra do Compose. Corrigi o teste e a classificação das mídias finitas. As [seis migrações independentes](C25/dados/preliminar/atualizacao-inicial.csv) passaram.
2. A [comparação preliminar](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50667829541) revelou [um fatal nos dois 404 ao vivo da C25](C25/dados/preliminar/emulador.csv). O primeiro segmento foi recuperado. A duração registrada pelo motor incluía a resposta inicial demorada e a segunda carga. Somar esse tempo ao histórico de transferências normais podia inviabilizar a próxima tentativa. A revisão seguinte excluiu esse valor. Também identifiquei uma leitura de progresso salvo após a troca de canal. Com um identificador sintético compartilhado, o início da nova fonte coincidiu com a posição final do VOD anterior. Bloqueei essa leitura durante a transferência de posição ao vivo. Ante a ausência dos tempos internos por requisição, a atribuição individual da segunda falha ao estimador continua uma hipótese consistente com o teste.
3. Os testes locais detectaram uma comparação atômica incorreta com inteiros reempacotados. Corrigi o consumo único da amostra com uma referência estável. As execuções das revisões superadas foram canceladas. A compilação da primeira revisão ficou sem avanço observável durante a compilação Kotlin simultânea. Separei os testes de Debug e Release no Actions. Não foi possível atribuir o atraso com segurança à memória.
4. Na [rodada intermediária](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50670878740) os quatro 404 transitórios foram recuperados. Uma contraprova com busca deliberada, porém, revelou uma [regressão na troca de fonte](C25/dados/intermediaria/transicoes.csv). Os marcadores caíram de 4.108 para 1.811 após a troca, cerca de 95,8 s. A janela nova de 150,150 s recebeu a posição de 15,285 s da janela de 60,060 s. O [APK intermediário](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50670867655) ficou fora da publicação. A revisão final passou a preservar a distância ao fim da mídia publicada quando a janela de destino é maior, contínua e comporta o atraso. Se não houver posição segura nesse caso, o player mantém o ponto natural da origem de destino.

## Reprodução e auditoria

- Para repetir o laboratório, use uma cópia da árvore TV na revisão publicada com a pasta [C25/lab](C25/lab) do relatório. Na raiz do repositório, execute `bash docs/optimization/tcl-p755/C25/lab/reproduzir.sh`. Use ambiente de build Android do projeto, JDK 17, Bash, FFmpeg com libx264 e drawtext, fontes DejaVu e Python com NumPy. O script cria uma pasta temporária e informa seu caminho. A lista de reprodução, os segmentos, os logs e os CSV são sintéticos. Os tempos podem variar.
- Os testes com emulador estão em `scripts/c17/duration.sh` e `scripts/c17/upgrade.sh`. O fluxo manual de CI usa `tcl_android_fixtures_only=true` e `tcl_lab_stage=repair`. As instalações de teste e respectivos hashes aparecem no [registro de instalações](C25/dados/instalacoes.csv). Os relatórios preservam as medições mesmo após a expiração dos artefatos temporários.
- Para verificar os dois APKs baixados, execute na raiz `python3 docs/optimization/tcl-p755/C25/lab/conferir-apk.py caminho/C24.apk caminho/C25.apk` com Python 3.11 ou posterior, `ANDROID_HOME`, Build Tools 35.0.0 e Java. Consulte [C24](C25/dados/C24.json), [C25](C25/dados/C25.json) e os [identificadores de execução e hashes dos artefatos](C25/dados/publicacao.json).
- Nos próximos testes físicos, são úteis versão, horário, título ou canal, add-on, ação imediatamente anterior, segundos aparentemente perdidos ou repetidos, reserva, evento `hls_segment_404`, erro do player, tentativa, resolução, retorno de imagem e som. Para correlacionar uma ocorrência, preserve os horários e remova credenciais, cookies e URLs assinadas dos registros.

O projeto Mobile não foi alterado. Este relatório não atribui uma causa à CDN ou ao add-on. Não foram realizados testes físicos da C25, medição de CPU na TCL, avaliação de HDR ou Dolby, sincronismo labial na saída da TV, nem comparação contemporânea com o aplicativo oficial na mesma origem.
