# NuvioTV Plus para TCL P755 · C44

**1.2.0-beta.4-tcl-c44 · 1129 · FullRelease · ARM 32 bits · 28 de dezembro de 2026**

[Baixar o APK](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-44/NuvioTV-Plus-TCL-P755-Candidato-44.apk) · [Publicação no GitHub](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-44) · [Dados e verificadores](C44/validacao/)

Instale sobre a C43. Preserve os dados do aplicativo e os perfis. O APK mantém o pacote, o certificado e a arquitetura. A distribuição da série de candidatas continua marcada como pré-lançamento no GitHub. Este é o único APK da C44.

## O que a versão resolve

- Em filmes, séries e animes, a busca para trás mantém uma referência segura enquanto a posição indicada pelo player for incompatível com o destino e o tempo transcorrido. A C44 distingue a preparação do player, a reprodução e o progresso que pode gravar. Ao trocar de episódio, trata o progresso do item que está saindo antes de substituí-lo.
- Se surgir erro 502 ao abrir a mesma mídia sob demanda depois de um recuo, a recuperação verifica se o destino continua válido antes de preparar ou reconstruir o player. A proteção considera pausa, retomada, fim da espera, falhas repetidas, nova busca e mudança de item. Uma posição antiga não deve se sobrepor a um novo comando. O caminho é específico para VOD. Mantivemos as regras de recuperação ao vivo, a prioridade da mesma fonte e as esperas do servidor.
- O histórico distingue comandos e tentativas, preserva evidência do primeiro intervalo válido depois de uma falha e evita atribuir uma resposta atrasada à busca seguinte. O código verifica a resposta parcial HTTP 206 e o intervalo recebido. O registro HTTP isolado não comprova que uma cena foi vista.
- Ao vivo, a verificação reconhece mais combinações de segmentos HLS de durações diferentes. O retorno aceita uma posição inicial dentro do primeiro segmento de um grupo compatível quando ainda há prova única e margem segura. Ao atualizar a playlist, a C44 revalida o grupo e a parte seguinte da janela. A opção **Pular trecho repetido** reavalia o alvo ao clicar e informa a distância planejada e a reserva no diagnóstico.
- Foram mantidos os limites do retorno natural de 2.200 ms no total e 850 ms sem progresso, os 1.600 ms da verificação opcional e os 800 ms de validade restante na confirmação. Não houve redução geral da margem de segurança.

## O que foi validado

| Verificação | Resultado |
| --- | --- |
| JVM FullDebug | 4.300 aprovados, 1 ignorado por dependência externa |
| JVM FullRelease | 923 aprovados, seleção do workflow |
| Métodos já aprovados na C43 | 4.261 em Debug e 884 em Release preservados, conferidos por classe e método |
| Casos C44 por variante JVM | 39, divididos entre 14 HLS, 14 HTTP e 11 VOD |
| Android TV | 101/101 no trabalho principal, 93 na suíte e 8 nas verificações adicionais |
| Laboratório de intervalos HTTP | 16/16 execuções, incluindo controles e repetições em ambas as versões |
| Migrações C43 → C44 com reinicialização | 6/6 nas combinações BLOCK, ASK e ALLOW com a opção ligada e desligada. Nenhum ANR ou encerramento nativo registrado |
| Temporizador | 3/3 nas escalas 0, 0,5 e 1 |
| Continuidade histórica local | 788/788, com 260 casos C40 e 528 ensaios adicionais |
| Laboratório de reprodução ao vivo | 98 trocas, 49 em cada versão, com 36 pares na comparação principal |
| Biblioteca nativa ARM | 28/28 com o mesmo SHA-256 individual da C43 |

As contagens são de grupos com finalidades distintas e incluem repetições. Não devem ser somadas como casos únicos. A suíte Android usou FullDebug em emulador Android TV API 36 x86_64. A distribuição foi verificada no FullRelease ARM. Nenhum resultado deste documento é uma medição física da C44 na TCL P755.

## VOD e recuperação após HTTP 502

Na comparação com a mesma mídia sintética, o recuo solicitado foi de cerca de 152,3 s para **142,138 s**. Os números vêm do [registro por cenário](C44/validacao/vod.csv). A coluna de retomada mede a espera até a amostra em reprodução. A posição reaberta inclui o avanço até a observação.

| Ensaio | Versão | Retomada | Posição salva | Posição na reabertura |
| --- | --- | ---: | ---: | ---: |
| Direto | C43 | 1.331 ms | 142,504 s | 143,683 s |
| Direto | C44 | 1.358 ms | 142,449 s | 143,355 s |
| Um 502 transitório | C43 | 1.745 ms | 142,189 s | 143,753 s |
| Um 502 transitório | C44 | 1.520 ms | 142,229 s | 143,647 s |
| Falha persistente, pausa e reconstrução | C44 | 41.824 ms | 142,000 s | 143,967 s |

O ensaio persistente injetou 14 respostas 502 e registrou dois erros finais do player. A posição pendente foi de 142,000 s. Depois da pausa e da reconstrução houve progresso de vídeo e áudio, com amostra de reprodução em 143,058 s. A reabertura ficou 1,829 s à frente do destino solicitado. Esses valores atestam a recuperação neste cenário. A espera de 41,824 s ainda é longa. Não há amostra equivalente da C43 nessa variante persistente para calcular ganho de velocidade.

A diferença de 38,117 s entre o destino e uma amostra PLAY da C42 não reapareceu nesses testes. O material original não prova salto visual nem que o 502 tenha sido a causa. O episódio de aproximadamente 49 s da C36 envolvia manifesto ao vivo. Não usamos esse tempo como referência quantitativa de uma mídia progressiva.

## Continuidade HLS em Android TV

As ordens ACCA e CAAC alternaram controle e candidata. Em cada linha há 12 comparações por versão. O tempo é a mediana até áudio e vídeo progredirem em conjunto. O deslocamento de cena estima a diferença na mídia sintética em relação à cena anterior. Valor negativo indica repetição e positivo indica avanço. [Trocas individuais](C44/validacao/cenas.csv) · [Medidas e pares](C44/validacao/tempos.json)

| Condição | Confirmações C43 → C44 | Tempo C43 → C44 | Deslocamento mediano C43 → C44 |
| --- | ---: | ---: | ---: |
| Atraso deliberado | 12/12 → 11/12 | 2.960,5 → 2.769 ms | +0,834 → +0,709 s |
| Trecho comum | 12/12 → 12/12 | 1.871 → 1.915 ms | +0,584 → +0,626 s |
| Reserva insuficiente na troca direta | 0/12 → 0/12 | 2.060,5 → 1.788,5 ms | −41,604 → −41,479 s |

**Limitação observada.** Nos dois primeiros grupos a C44 confirmou 23 de 24 trocas, ante 24 na C43. Em CAAC, etapa 3, repetição 0 de ab-delayed, faltou confirmação e o player conservou o atraso deliberado (USER_INTENT). Houve recuo estimado de 11,261 s na primeira imagem e 7,591 s na retomada conjunta, após 4.045 ms. O registro não isola a origem dessa perda de confirmação. Embora a mediana de tempo do grupo tenha diminuído, 8 dos 12 pares demoraram mais na C44 e a mediana das diferenças individuais foi de +71 ms. Não há ganho uniforme.

No grupo sem reserva a cena desejada tinha mediana de 3,020 s de conteúdo ainda disponível para uma exigência de 31,5 s. A troca direta ainda pode repetir cerca de 42 s. Somar 42 s à posição não oferece uma correção segura.

| Retorno em ensaio separado, uma observação por versão | C43 | C44 |
| --- | ---: | ---: |
| Direto sem correspondência | +36,411 s | +39,206 s |
| Depois de ida e volta sem correspondência | +47,756 s | +47,381 s |
| Com equivalência confirmada | +0,459 s | +1,126 s |
| Somente relógio sem confirmação | −5,589 s | −5,339 s |

Na volta com prova, a primeira imagem ficou em +0,125 s na C43 e +1,126 s na C44. A retomada conjunta levou 2.035 e 3.079 ms, respectivamente. As diferenças nessa observação justificam acompanhamento. O caso sem prova de −5,339 s é distinto do retorno confirmado investigado desde a C42. A amostra não permite atribuir uma regressão generalizada nem declarar eliminados os saltos.

## Ensaios controlados de segmentação

Com uma configuração sintética de agrupamento diferente, a C43 identificou 0/24 correspondências compatíveis e a C44 identificou 24/24. Ambas rejeitaram os 192 controles inseguros. O ganho calculado para o salto manual ficou entre 13,15 e 15,45 s nesse conjunto. É distância planejada, sujeita à janela e à confirmação no instante do clique. [Controle](C44/validacao/local/direita43.csv) · [Candidata](C44/validacao/local/direita44.csv)

No [ensaio local HTTPS](C44/validacao/https-final.csv) houve 16 alvos confirmados corretamente, 16 recusas por variante, 8 por tempo, 4 por conteúdo mutável e 4 por divergência de dados. Os 120 segmentos de controle foram conferidos. Como a cópia do conjunto histórico não trazia todas as tabelas auxiliares, os tempos foram lidos dos segmentos com ffprobe e a matriz foi recomposta dos casos C41. Os resultados de referência foram comparados com os CSV versionados.

## Instalação e conferência na televisão

1. Instale o APK sobre a C43. Confira a versão 1129. Não limpe os dados do aplicativo.
2. Preserve o buffer de 15/45/5/3 s, histórico de 0 s, memória nativa, gerenciamento automático e alvo de 200 MB. Mantenha Cloudflare e deixe desativados o buffer maior, o cache VOD em disco e a rede paralela personalizada. A atualização não redefine essas preferências.
3. Salve os diagnósticos anteriores. Para separar a nova sessão, limpe somente os registros de diagnóstico. Em VOD, recue dez segundos, espere o vídeo e o áudio avançarem, saia e reabra em Continuar assistindo. Repita ao mudar de episódio.
4. Para ESPN ou SporTV no BestCine, inicie pela fonte 01 e use **Verificar antes de trocar** para ir até a 03 e voltar. Se não houver prova, mantenha a fonte saudável. Repita a partir da 03. Observe o botão **Pular trecho repetido** e anote a cena antes e depois de cada ação. Compare também HBO Plus entre as fontes disponíveis. A cobertura física de BestCine e Fênix TV continua em aberto.
5. Se ocorrer erro, registre horário, canal ou tipo de mídia, comando, espera, posição salva e reaberta. Preserve a privacidade dos perfis e omita URLs, credenciais e tokens.

## Procedência e publicação

| Item | Identificação |
| --- | --- |
| Branch | `nuviotv-tv-p755` |
| C43 de controle | `3831161c7576073fc2da7b031e07a04524e1e1ed` |
| C44 compilada e marcada | [`02906b16c0dd2b481f222332d517cbc1ab51c4f9`](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/02906b16c0dd2b481f222332d517cbc1ab51c4f9) |
| Tag | `tcl-p755-candidato-44` |
| Aplicativo | `com.nuvioplus.tv.tclp755` · armeabi-v7a · mínimo API 24 · alvo API 36 |
| Certificado SHA-256 | `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d` |
| APK publicado | 72.806.897 bytes · esquemas v2 e v3 |
| SHA-256 do APK | `918c6fdf9e7fbc083a32b0afc92fad29b9371463e1a4996e2862ea0940793d8f` |

A integração reuniu as alterações HLS, VOD e HTTP com a revisão R3. A revisão final atualizou o código de versão, a migração desde a C43 publicada e o ensaio Android de falha persistente. O [plano local](C44/PLANO-E-VALIDACAO-A.md) registra a etapa anterior à publicação. A referência para continuidade é a branch remota com o presente relatório. Nenhuma nova integração dos patches locais é necessária.

[Compilação e JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52315739298) · [Laboratório Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52315745007) · [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52325880348) · [Envio do APK](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52326061676)

O fluxo protegido usou a referência `tcl-signing-v3`. Foram comparadas as 1.100 entradas de conteúdo antes e depois da assinatura, a identidade do aplicativo, as permissões, a revisão integrada, o alinhamento, as bibliotecas e o certificado. Depois da publicação, o arquivo baixado pelo endereço público foi comparado byte a byte com o APK assinado.
