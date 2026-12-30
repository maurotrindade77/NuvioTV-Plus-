# NuvioTV Plus para TCL P755 · C50

[Baixar o APK assinado](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-50/NuvioTV-Plus-TCL-P755-Candidato-50.apk) · [Publicação](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-50) · [Código compilado](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/c4d094372ab83f4eaccaea4f7df645c056125967)

Versão `1.2.0-beta.4-tcl-c50`, código 1135, pacote `com.nuvioplus.tv.tclp755` para ARM de 32 bits. A referência de atualização é a [C49](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/5b394749bfd22681cfc079f74cd49ebfe0f13ee6), código 1134.

## Motivo e escopo

O relato original foi de travadas durante um anime na C48, sem diagnóstico da sessão. A C49 acelerou o acesso a canais e ao seletor, mas a árvore do player era a mesma da C48. Uma pausa pode ter origem na entrega, na faixa de vídeo, no áudio ou nas legendas. O relato isolado não determina qual delas ocorreu, nem se a fonte usava HLS.

A comparação inicial com [NuvioTV oficial](https://github.com/NuvioMedia/NuvioTV) apontou oportunidades no tratamento de paradas e de legendas. A C50 mantém o Media3 e as bibliotecas da C49. Não houve substituição global do mecanismo de reprodução. A aba de esportes, a abertura de canais, a Biblioteca e os perfis permanecem no código anterior. Foram mantidos os limites dos add-ons, a prioridade de recuperação da mesma fonte, o DNS Cloudflare, a memória nativa, o gerenciamento de memória e as opções de buffer. Nenhuma migração de preferências foi introduzida.

## Qualidade e continuidade

Na C49 o medidor aplicava um mínimo de 25 Mbps ao HLS mesmo quando a estimativa já havia caído. A C50 conserva o arranque e permite que a estimativa medida reduza a taxa considerada pelo seletor em VOD HLS concluído, com duração conhecida e ao menos duas variantes de vídeo suportadas no grupo adaptativo selecionado. Após duas ou mais amostras relevantes, pelo menos 512 KiB e 500 ms acumulados, a regra pode entrar se a estimativa ficar abaixo de 25 Mbps com reserva de até 12 s ou em queda superior a 500 ms entre observações. A subida do limite exige três medições saudáveis com pelo menos 8 s disponíveis. Segmentos baixados em menos de 80 ms também podem comprovar uma recuperação da conexão.

Ficam de fora fontes em taxa única, seleções manuais, canais identificados como ao vivo mesmo com lista estática, mídia dinâmica e anúncios. Em arquivos progressivos a qualidade disponível depende do próprio arquivo. A troca automática exige variantes na mesma fonte. Não há consulta extra ao add-on para trocar qualidade.

O novo tratamento de VOD paralisado exige vídeo já iniciado, conteúdo HTTP com suporte a reposicionamento, rede validada, intenção de tocar e reserva consistente. A reserva mínima considera 5 s, o valor de reinício com 1 s de margem e a velocidade de reprodução. O player deve estar em BUFFERING sem avanço de posição, bytes, leitura, filas, vídeo ou áudio, sem carregar ativamente. A observação contínua de 15 s e a espera de recuperação de 2 s fazem a primeira tentativa ocorrer por volta do segundo 18 no ensaio. A posição e as condições são verificadas novamente antes da intervenção.

A tentativa adicional é única na sessão, no mesmo item e na posição de reprodução. Não há avanço para a ponta do buffer. Mudanças de intenção, rede, busca, trilhas ou progresso podem vetar a ação. O modo de túnel, a reprodução em segundo plano, a pausa manual e o final do conteúdo também têm proteções. Se a preparação não resolver, o usuário pode escolher. Os caminhos anteriores para erros HTTP, conexão indisponível, esgotamento de buffer e transmissões ao vivo continuam separados. Não há garantia de recuperar uma cena ausente na origem.

## Legendas, áudio e diagnóstico

- Para ASS/SSA externa HTTP(S) e renderizador compatível, a C50 reaproveita o libass. O tratamento do texto e a instalação da faixa ocorrem fora da thread da interface. A troca invalida trabalhos antigos. O caminho anterior é mantido quando a combinação não é compatível. Se o arquivo falhar no novo caminho, a legenda pode ficar desativada até nova seleção.
- Uma preferência parcial durante a recuperação preserva também a outra faixa. A escolha é refeita sobre as trilhas disponíveis. O sucesso depende da presença de uma faixa correspondente.
- Em legendas externas de texto, o índice dos fins cumulativos elimina a varredura dos intervalos já expirados. Em sobreposições longas, ainda pode ser necessário varrer múltiplos intervalos. O índice usa oito bytes por entrada além da estrutura do vetor.
- Os registros locais FLOW distinguem pausas breves até 3 s (SHORT), descartes de quadros (DROPS), falta de dados no áudio (AUDIO) e períodos sem progresso nos contadores (QUIET, VIDEO e SOUND). Em cada tentativa existe um intervalo de 30 s por tipo de registro. A tela resume o último indício. O registro FLOW mais recente e as amostras próximas recebem prioridade dentro dos limites já existentes. Nenhuma coleta remota foi adicionada.
- As amostras incluem contexto de reserva, posição e atividade de carga. Contadores do decodificador não garantem que o quadro tenha sido exibido no painel. Aumentar o buffer ou intervir ao primeiro descarte de quadro poderia causar outros problemas. A C50 usa esses indícios para diagnóstico.

## Experimentos locais

O [modelo de entrega](C50/validacao/Reserva.java) usa o [seletor adaptativo do Media3](C50/validacao/EnsaioHls.java), o medidor da C49, a política de estimativa da C50 e o controle de carga. Simulamos quatro taxas de vídeo AVC de 1, 3, 6 e 12 Mbps, segmentos de 2 s, início aos 10 min com 15 s de reserva, velocidade 1x, passos de 20 ms e buffer 15/45/5/3 s. Na comparação fixa há apenas a opção de 12 Mbps. A estimativa é idealizada a partir do segmento baixado, sem concorrência, latência adicional, reprodução física, áudio ou processamento de imagem. O experimento isola a decisão adaptativa em VOD elegível. Os resultados não estimam a probabilidade de travar na TV.

| Entrega simulada em 90 s | Pausas C49 | Espera C49 | Pausas C50 | Espera C50 |
|---|---:|---:|---:|---:|
| 8 Mbps | 5 | 19 s | 0 | 0 s |
| 10 Mbps | 1 | 2,62 s | 0 | 0 s |
| 30 Mbps | 0 | 0 s | 0 | 0 s |
| 2 Mbps | 4 | 61 s | 1 | 8,02 s |
| 2 Mbps e depois 50 Mbps aos 30 s | 1 | 13,26 s | 1 | 8,02 s |

Em 8 Mbps a C50 iniciou dois segmentos de 12 Mbps e 51 de 3 Mbps. Na fonte fixa de 12 Mbps as cinco pausas persistiram. O benefício exige aceitar a redução de qualidade. Em 30 Mbps as duas versões permaneceram em 12 Mbps. Em 2 Mbps a queda inicial ainda esgotou a reserva. [Matriz completa](C50/validacao/hls.csv) com 72 combinações, janelas de 90 s e 45 min e duas políticas de carga. Para repetir, compile os dois Java com o classpath de teste Android da C49 e a classe VodHlsEstimate da C50, e execute Reserva.

O [ensaio de legendas](C50/validacao/Ensaio.kt) comparou lista e índice em 103.721 consultas, incluindo sobreposição, duração aberta, fronteiras e posições aleatórias. Não houve diferença de conteúdo ou ordem. [Tempos da JVM](C50/validacao/legendas.txt) medem a consulta em memória e não a renderização na TCL. O ensaio usa os métodos internos da C50 no mesmo módulo de testes.

## Validação oficial

[Compilação e testes](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52736874468) · [Laboratório Android TV](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52733966055) · [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52741376290) · [Publicação](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52741518343)

| Verificação | C49 | C50 |
|---|---:|---:|
| Testes FullDebug aprovados | 4364 | 4394 |
| Recorte FullRelease aprovado | 995 | 1025 |
| Métodos da suíte Android principal | 107 | 108 |
| Atualizações com reinício | 6 | 6 |

[Comparação JVM](C50/validacao/jvm.json) · [Interface e navegação](C50/validacao/interface.json) · [Reinícios](C50/validacao/reboot.json)

O teste nativo de ASS substitui e retira uma faixa com o mesmo item e posição pendente. Não prepara o vídeo e não mede a composição visual durante a reprodução. Os testes de reinicialização conferem a prontidão do Android e os registros de encerramento. O teste externo de detecção de taxa de quadros permanece ignorado no Debug.

A primeira [compilação](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52733522328) e a primeira [matriz Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52733526198) foram canceladas ao revisar os segmentos rápidos e o isolamento dos canais. Essas execuções não entram nos totais. Na compilação isolada local, a mistura de classes da C49 com assinaturas novas e a ausência de recursos de teste causaram erros de montagem e de execução. Removendo as classes antigas do caminho e incluindo o mesmo módulo e os recursos, os 55 testes locais passaram, entre eles os 30 casos novos da C50. Os números oficiais vêm de checkouts próprios do GitHub Actions.

O [primeiro relatório JVM da revisão integrada](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52733961507) parou após a execução dos testes porque a descoberta de classes no verificador só abrangia até C49. O XML Debug dessa rodada passou na conferência corrigida. A compilação e os testes JVM foram repetidos. O [laboratório Android](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/a40920b1d549a9848b8da00b21af566292af5db6) usa o commit pai do APK. A [única diferença](https://github.com/maurotrindade77/NuvioTV-Plus-/compare/a40920b1d549a9848b8da00b21af566292af5db6...c4d094372ab83f4eaccaea4f7df645c056125967) é a inclusão de C50 no padrão de descoberta dos relatórios JVM do workflow. A árvore Git de app, incluindo os testes, é idêntica, com SHA `c0146db5c169271654613ad02b6ccd7311d3d210`. Os scripts do laboratório também são idênticos.

## Regressão de troca de fontes e reabertura

[98 trocas sintéticas](C50/validacao/cenas.csv) e [medianas](C50/validacao/tempos.json) em milissegundos. Cada linha resume 12 pares em ordem alternada. O tempo de retomada exige áudio e vídeo. A cena negativa representa repetição. A coluna final conta as confirmações de equivalência na C50.

| Cenário | Pares | Retomada C49 | Retomada C50 | Cena C49 | Cena C50 | Provas C50 |
|---|---:|---:|---:|---:|---:|---:|
| Direta sem reserva suficiente | 12 | 1577,0 | 1524,0 | -41666,625 | -41750,04 | 0 |
| Com atraso deliberado | 12 | 1610,0 | 1744,0 | 625,625 | 667,33 | 12 |
| Com trecho comum | 12 | 1522,5 | 1590,0 | 458,79 | 563,06 | 12 |

Houve 24/24 confirmações elegíveis na C50. Com trecho comum a diferença das medianas foi de 67,5 ms. A C50 levou mais tempo em 9 dos 12 pares. Esses tempos medem a troca de fonte no emulador. Eles têm finalidade diferente dos registros de pausa em uma reprodução contínua.

Nos [retornos individuais](C50/validacao/retorno2.csv) os deslocamentos de cena foram 36,536 s no retorno direto, 48,257 s após ida e volta, 0,667 s com prova e -6,173 s no ensaio de relógio. A limitação de saltos sem correspondência persiste. Prefira verificar antes de trocar.

No [ensaio VOD](C50/validacao/vod.csv) de HTTP 502 persistente a retomada levou 23,459 s. A posição gravada foi 142,0 s e a reabertura foi observada aos 143,35 s. Esse caso usa servidor sintético. Para refazer as estatísticas das trocas execute `python3 tempos.py cenas.csv` em `C50/validacao`.

## Instalação e teste físico

O [arquivo público](C50/validacao/public.json) foi baixado novamente e comparado byte a byte com o assinado. O pacote, as permissões e as 28 bibliotecas nativas coincidem com a C49. O APK passou pela verificação de alinhamento e pelas assinaturas v2 e v3.

- SHA-256 do APK `b7e6fd0ad376c83dc0dca442a02d45bec910647fbfe1fb690cc38582d91d2317`
- Certificado SHA-256 `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d`
- Tamanho de 72909297 bytes
- [Hashes das evidências](C50/validacao/arquivos.sha256)

Instale sobre a C49 sem apagar dados. Na TCL, mantenha as personalizações e teste o mesmo episódio e fonte, incluindo um trecho com legenda ASS. Confira se mudar de legenda conserva a posição e se as faixas permanecem após a retomada. Se ocorrer uma pausa, guarde os diagnósticos ao fim do episódio. Anote o horário aproximado, o tipo de fonte e se o áudio continuou. A avaliação física segue pendente.
