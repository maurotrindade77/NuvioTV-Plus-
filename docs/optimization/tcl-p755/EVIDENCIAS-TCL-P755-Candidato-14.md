# NuvioTV Plus TCL P755 · Candidato 14

## Base e evidência de campo

O C14 parte da branch `nuviotv-tv-p755` em `02c531cabbd3a6760ea446140f72c0f28ebe9f42`, que inclui os quatro commits posteriores ao APK do C13. A referência instalada na TCL era `02aed96dd120abb101aedd55c41ab3680faea2de`. [Branch TCL](https://github.com/maurotrindade77/NuvioTV-Plus-/tree/nuviotv-tv-p755) · [Release do C13](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-13)

| Sessão informada na TCL com o C13 | Evidência e interpretação |
| --- | --- |
| SporTV pelo BestCine, 3 min 49 s | A TV registrou três pausas de buffering de 6,778 s, 1,248 s e 1,031 s, cinco erros 2000 e seis tentativas. As duas primeiras falhas reabriram rapidamente. A terceira levou à espera de cerca de 2 s. A quarta tentativa registrou progresso estável antes dos dois erros finais. Esse marco permite um novo incidente, então a contagem da sessão inteira não demonstra, por si só, que o limite foi ultrapassado. |
| Fênixtv, 15,420 s | Ocorreu uma pausa a 10,098 s, seguida de erro 2000 e uma única reabertura. A segunda tentativa registrou primeiro quadro após 394 ms. A presença de imagem e áudio na saída depende de observação na TV. |

O código 2000 do Media3 é genérico. As posições próximas de 60 s são relativas à janela do player. O registro de HTTP concluído confirma a transferência anterior, e a sequência da playlist efetivamente aplicada precisa de uma observação própria. A causa dos incidentes em campo permanece aberta. [Códigos do Media3](https://developer.android.com/reference/androidx/media3/common/PlaybackException) · [Janela ao vivo](https://developer.android.com/media/media3/exoplayer/live-streaming)

## Recuperação e diagnósticos

- No C13, o teste de regressão chegou ao limite de duas preparações rápidas no player original. Ao instanciar um substituto para a mesma fonte, o terceiro erro preparou novamente, sem progresso sustentado. O teste local apontou uma falha entre cinco casos, exatamente na chamada adicional a `prepare()`. Em C14, o mesmo teste exige zero preparações rápidas no substituto e passa.
- O C14 vincula o contador à sessão daquela fonte. Um incidente tem até duas reaberturas rápidas e três reaberturas com espera, observadas as regras de `Retry-After` e renovação. Em seguida, o player oferece **Tentar novamente**. O limite volta a ficar disponível por escolha explícita do usuário, troca de fonte ou recuperação comprovada por 12 s de observação e avanço de pelo menos 2 s na posição enquanto o player está em reprodução, com a mesma geração de fonte.
- Em **Configurações → Reprodução**, os dois diagnósticos correlacionam eventos pelo ID local da sessão e da tentativa, com tempo monotônico. A requisição só aparece quando a mesma cadeia de exceções permite associá-la à carga registrada. Abertura, primeiro quadro, READY, relógio de áudio, progresso estável, espera e ação tomada são eventos distintos. Em HLS, o marcador de sequência refere-se à playlist aplicada pelo player, com a variante representada por um número local. Uma falha de carga, um cancelamento e uma falha terminal mantêm marcadores próprios.
- O armazenamento por perfil mantém as três últimas sessões ao vivo encerradas. O registro antigo migra com sua condição de encerramento original e data indisponível quando ausente. As tentativas recentes preservam a expiração já usada. Os registros usam categorias, identificadores locais e números. A coleta reaproveita eventos do player e não abre consultas próprias.
- Em **Fontes**, o cartão focado ganha azul aço e contorno claro, com tamanho e posição mantidos. O selo **Assistindo** acompanha a fonte em reprodução. Idioma e Qualidade passam a compartilhar alinhamento, tamanho de rótulo e estados de foco. O filtro aparece como `4K · quantidade` e a fileira de idioma resume os casos em que todas as fontes estão sem classificação. Os fluxos de VOD e de outro episódio usam os mesmos componentes.

## Resultados por ambiente

| Ambiente | Cenários e resultados |
| --- | --- |
| Cloud, código publicado do C13 | Na prova JVM com player simulado, duas chamadas a `prepare()` estavam dentro do limite e a preparação adicional no substituto ocorreu. A asserção de zero chamadas naquele substituto falhou. Quatro outros casos passaram. |
| Cloud, C14 | 33 testes FullDebug dirigidos aprovados. Incluíram limites e cancelamento de callbacks antigos, política de renovação, retenção dos eventos críticos, privacidade, histórico em disco após reabrir o DataStore, migração, isolamento entre perfis e filtros. A compilação dos testes instrumentados passou após ajustar o valor padrão da sequência no fixture VOD existente. |
| FullRelease no GitHub Actions | FullDebug, 3.927 aprovações e um ignorado. FullRelease dirigido, 379 aprovações. Zero falhas nas duas suítes. Passaram a montagem minificada e as verificações de login, avaliações públicas, TMDB, ABI, membros do extrator Matroska usados por reflexão e ausência da permissão do atualizador. [Build e evidências JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48800901818) |
| Android TV API 36 no GitHub Actions | 20 testes FullDebug aprovados, sem falhas ou ignorados. O aparelho emulado anunciou `x86_64,arm64-v8a`. A rodada usou os caminhos de produção do Media3 e do Compose TV com mídia e servidor controlados. [Execução e artefato](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48800901333) |

| Reprodução controlada no Android TV | Resultado |
| --- | --- |
| Live saudável, atraso de segmento | A reprodução saudável manteve o player com zero buscas e sondagens extra. Um atraso de 6 s no corpo de um segmento causou buffering e a reprodução retomou na mesma tentativa, sem renovação. A sessão encerrada e a tentativa conservaram a sequência aplicada, o quadro e a correlação. |
| Playlist fixa com HTTP 200 | O Media3 classificou `playlist_stuck`. O teste observou duas reaberturas rápidas, três com espera, substituição do player, zero buscas ao add-on e o estado terminal com **Tentar novamente**. O teste inteiro durou 67,251 s. O teste JVM comparável do C13 isolou a reabertura rápida adicional que ocorria após substituir o player. |
| Reset de sequência | O Media3 classificou `playlist_reset` após o servidor retroceder a sequência. A fonte da reprodução recuperou o primeiro quadro na segunda tentativa, após uma reabertura rápida e zero buscas ao add-on. |
| Segmento HTTP 503 | O diagnóstico anotou erro HTTP 503 de segmento e a reprodução continuou na mesma tentativa. Zero buscas ao add-on. |
| Renovação legítima, VOD e fontes | Um aviso transmitido como mídia finalizada renovou a fonte ao vivo com uma busca direcionada. Passaram a restauração de VOD com áudio e vídeo após cancelar prévia de seek, as legendas do stream, a seleção de outro episódio, a navegação por filtros mistos e desconhecidos, a recuperação de lista vazia, DASH, o diagnóstico DNS e as avaliações de episódios com fixture. Em 108 fontes, o filtro encontrou 105 antes de paginar 100, sem novas buscas, sondagens ou troca de player. |

Exemplos sanitizados da forma dos eventos, com IDs e tempos variáveis omitidos. A sequência mostrada no app é a do último manifesto aplicado. Já `http=503` pertence a uma carga de segmento. O vínculo da carga fica `unknown` quando a exceção não corresponde a um evento de carga.

```text
player-error code=2000 cause=playlist_stuck resource=manifest http=unknown load=unknown
recovery=waiting waitMs=2000
recovery=reopen
player-error code=2000 cause=playlist_reset resource=manifest http=unknown load=unknown
recovery=window_fast
video-first-frame
load-error cause=http resource=segment http=503
```

O emulador exibiu **Playing** (Assistindo) em **Beta 720p** enquanto **Alpha 1080p** estava com foco. A navegação preservou a geometria do cartão e a fonte ativa até a confirmação. [Captura do painel Fontes](C14-fontes.png)

## Publicação e identidade

A revisão compilada e a tag leve `tcl-p755-candidato-14` apontam para `25c53e1e9677ffde63ff7aac3003f1cb5d9fc1e0`. As suítes do GitHub Actions e o APK usam essa revisão. O único arquivo da pré-release é o APK avulso, sem ZIP externo. Baixei o arquivo pelo link público depois de publicar. O SHA-256 coincidiu com o do artefato assinado, `apksigner` confirmou uma assinatura v2/v3 e a revisão, o alinhamento, o pacote, a versão e a ABI passaram na conferência. [Tag e pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-14) · [APK do C14](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-14/NuvioTV-Plus-TCL-P755-Candidato-14.apk)

| Campo | Valor verificado |
| --- | --- |
| Variante e ABI | FullRelease minificado, exclusivamente `armeabi-v7a`. O verificador encontrou 28 bibliotecas ELF32 ARM. |
| Pacote | `com.nuvioplus.tv.tclp755` |
| Versão | `1.2.0-beta.4-tcl-c14`, `versionCode` 1099 |
| Tamanho | 72.356.337 bytes |
| SHA-256 do certificado do C13 e do C14 | `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d` |
| SHA-256 do APK público | `1428612887925dd518edd2ef58b211167fc23bce373c03c7e55cf6243e38ec3c` |

O build assinado veio da tag protegida `tcl-signing-v3` e do ambiente `tcl-p755-signing`. O artefato unsigned expira em 18/12/2026 às 14:51:42 UTC e o assinado em 18/12/2026 às 14:52:56 UTC. A pré-release pública contém a cópia distribuída. [Assinatura](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48807105234) · [Verificação e upload](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48807294160)

### Commits do aplicativo e dos testes

- [`d63f43cf8`](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/d63f43cf8bfd743cd3248acdb6b6c991f00f9380) Limite de recuperação por sessão da fonte e diagnósticos locais.
- [`3367e007f`](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/3367e007f0839898de56873705e964ec9fff6315) Visual de foco e filtros em Fontes.
- [`58d49faff`](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/58d49faff562cd189bf4b97b666b1777206461ae) Cenários HLS instrumentados e versão C14 ARM32.
- [`25c53e1e9`](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/25c53e1e9677ffde63ff7aac3003f1cb5d9fc1e0) Valor padrão da sequência de teste para VOD, revisão compilada.

## Roteiro na TCL P755

A instalação do C14, a preservação física dos dados e as rodadas nos dois serviços permanecem pendentes na TCL.

1. Com o C13 ainda instalado, anote o canal, a fonte e as configurações de DNS, buffer, Wi-Fi e modo de imagem se for possível repetir a referência de campo. Use os diagnósticos já registrados quando a repetição do C13 não for viável.
2. Instale o C14 sobre o C13. Confira login, preferências e o histórico existente nos dois diagnósticos em **Configurações → Reprodução**.
3. Abra o mesmo canal e fonte do BestCine e ultrapasse 3 min 49 s de reprodução. Repita no Fênixtv e ultrapasse 15 s. Estenda as sessões quando possível. Anote tempo, carregamento, imagem, som e comandos do controle. Se houver travada, capture o diagnóstico de tentativas em até 15 min e a sessão ao vivo correspondente. Relacione o ID da tentativa, a causa tipada, a sequência aplicada e a ação de recuperação.
4. Durante a reprodução, mova o foco entre fontes e filtros e confira o selo **Assistindo**. Troque a fonte com OK. Repita com VOD e com fontes de outro episódio.
