# NuvioTV Plus para TCL P755 · Candidato 30

[Baixar APK FullRelease ARM32](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-30/NuvioTV-Plus-TCL-P755-Candidato-30.apk) · [Pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-30) · [Recibo](C30/validacao/recibo.json) · [Reprodução dos testes](C30/validacao/README.md)

**A correção principal evita usar a posição de uma janela de transmissão como se fosse a mesma cena em outra.** A C30 também separa o atraso selecionado pelo espectador dos reposicionamentos automáticos e mede onde ocorre a espera. Ainda há casos com repetição de aproximadamente 42 s e interrupção de cerca de 24 s após 404 persistente. Nenhum dos ensaios identifica a origem da pausa registrada na TCL do proprietário.

## Para testar na televisão

Instale sobre a C29, mantendo dados e configurações. Se o Android recusar a atualização, mantenha a versão instalada e registre a mensagem. O aplicativo é `com.nuvioplus.tv.tclp755`, versão `1.2.0-beta.4-tcl-c30`, código `1115`. A C29 usa `1114`. A assinatura, o pacote e a arquitetura permitem a atualização. A instalação real no aparelho ainda precisa ser confirmada.

1. Confira login, perfis, progresso, DNS e permissão HTTP. Mantenha as mesmas opções que usou na C29.
2. No SporTV pelo mesmo add-on, observe o relógio da transmissão, troque entre duas fontes e volte. Repita após voltar 30 s com o controle e após uma pausa. Se possível, filme alguns segundos antes e depois de cada troca, incluindo a primeira imagem. Registre separadamente Fênix TV e BestCine.
3. Se houver uma interrupção, use **Marcar problema**. Depois da retomada, deixe o vídeo seguir por mais 30 s, se possível. Fotografe o resumo, **Incidentes e retomadas**, **Rede e DNS** e a saída em **Ajustes → Reprodução → Log avançado de reprodução**. Uma pausa breve com carregamento, sozinha, não comprova 404.
4. Reproduza também um episódio pelo Sessão Fechada/TorBox. Verifique pausa, avanço, retorno, legenda e sincronismo da fala. Em material compatível, confirme HDR e a saída de áudio usada normalmente. Os arquivos de teste HD não cobrem esses formatos.

## O que entrou

| Frente | Comportamento e limite |
|---|---|
| Continuidade em HLS ao vivo | `HlsSourceHandoff.decide` prioriza identidade de segmento ou prova de conteúdo. Ao acompanhar o ao vivo sem correspondência, usa o início recomendado pelo destino. Fora dessa região, considera a distância até o fim publicado. Só estima um atraso automático quando a janela é contínua, há margem de mídia e o destino fica atrás do início recomendado. Um comando de posição diferente prevalece. A regra depende de uma transferência HLS válida com playlist disponível. |
| Intenção do espectador | `commandSeek`, `SafeMediaSessionPlayer` e a pausa manual identificam escolhas explícitas. Uma descontinuidade interna isolada deixou de marcar a sessão como atrasada. A intenção pode ser limpa ao voltar ao ao vivo, recuperar a janela ou reiniciar a sessão. O player ainda precisa conseguir representar o atraso no destino. |
| HTTP 404 e espera | `PlaybackTiming.kt` observa o avanço da playlist quando o log local está ativo. Estima a próxima atualização apenas com sequência consecutiva e cadência compatível, com tolerância de 500 ms. A observação posterior é um limite superior para a mudança. Não garante que o segmento procurado apareceu. Permanecem a espera de 2, 5, 15, 30 e 60 s por tentativa e a precedência de prazos maiores enviados pelo servidor. |
| Tempo de troca | `PlaybackLogRecorder` registra o primeiro evento de cada etapa por tentativa. A C30 mantém uma única cadeia de reprodução e o critério de correspondência da versão anterior. Não há segunda reprodução em paralelo, sondagem preventiva ou redução de qualidade para abreviar a troca. |

O log mostra `SOURCE VERIFIED` para destino confirmado, `USER_DELAY` para atraso escolhido, `WINDOW_DELAY` para estimativa, `DEFAULT` para ponto padrão e `OVERRIDE` quando o pedido original prevalece. Na linha `SOURCE ms`, `RELEASE` marca a volta da chamada de liberação, `MANIFEST` e `MEDIA` indicam os primeiros carregamentos concluídos. `VIDEO` e `AUDIO` marcam eventos dos decodificadores, `FRAME` o primeiro quadro informado, `CLOCK` o avanço do relógio de áudio e `PAIR` o progresso conjunto amostrado. São tempos acumulados desde o comando. Não devem ser somados. Um traço indica ausência de observação até o fechamento da linha.

`HTTP 404 WAIT` informa o prazo escolhido, a parcela indicada pelo servidor e a previsão opcional. `HLS LIST OBSERVED` registra a próxima mudança observada e a diferença para a previsão. Uma nova preparação pode suspender a leitura da playlist. Uma fonte diferente pode invalidar a comparação. A nova coleta não grava URL, conteúdo de cabeçalhos ou a impressão local da rota.

## Evidência da correção

Os testes `oneMillisecondNearEdgeCannotCopyAnUnrelatedPosition` e `substantialLagWithoutProofNeverCopiesOldClockOrForcesCatchUp` reprovaram na C29. O controle `identityWinsAcrossTheThreshold` passou nas duas versões. [Os nove testes da C30](../../../app/src/test/java/com/nuvio/tv/ui/screens/player/C30PlaybackTest.kt) passaram na bancada e nas duas variantes JVM do GitHub.

As [6.006 decisões por versão](C30/validacao/matriz.json) usam duas janelas sintéticas de 60,060 s e 150,150 s. O gerador conhece a origem das cenas. A lógica do aplicativo recebe as playlists. O sinal negativo indica repetição em relação à referência.

| Medida calculada | C29 | C30 |
|---|---:|---:|
| Posição solicitada de 48.050 ms | −96,096 s | −39,041 s |
| Posição solicitada de 48.051 ms | −39,042 s | −39,042 s |
| Posição solicitada de 51.135 ms | −42,126 s | −42,126 s |
| Maior recuo nas 3.003 posições sem atraso voluntário | 96,096 s | 51,032 s |

A mudança de 1 ms deixou de causar o salto de aproximadamente 57 s entre os dois primeiros casos. Nas janelas testadas, 2.403 decisões mudaram, todas com recuo menor. As 3.003 decisões com atraso voluntário coincidiram. Os 17 casos dirigidos incluíram ordem inversa das fontes, segmentos comuns, bytes alterados, leitura parcial e margem curta.

**Uma contraprova mostra o limite dessa melhora.** Ao adiantar apenas o relógio editorial da segunda transmissão em 15,015 s, 1.202 das 2.403 decisões alteradas ficaram à frente da cena de referência, com avanço de até 9,009 s. A C29 repetia 81,081 s nesse subconjunto. Nenhum desses alvos da C30 ultrapassou o início recomendado pelo destino. A [simulação](C30/validacao/variacao.csv) mede sensibilidade a uma origem desconhecida. Não estima frequência na TV.

## Comparação no Android TV emulado

A [série de 18 cenários por versão](C30/validacao/ab.csv) usou os mesmos arquivos, servidor local e classes de teste. Cada versão rodou em um emulador diferente. Um dos testes levou o erro até a recuperação completa. Em outros, o servidor voltou antes de o conteúdo em reserva terminar.

| Cenário | C29 | C30 |
|---|---:|---:|
| 404 persistente, do primeiro erro do player até avanço conjunto | 23,707 s | 23,563 s |
| Bloco ausente, mesma medida | 23,576 s | 23,567 s |
| Retorno tardio em `hole-fourth`, mesma medida | 2,656 s | 2,860 s |
| `hole-return`, erros fatais do player | 0 | 0 |
| Troca sem correspondência, posição observada menos a cena de referência | −41,899 s | −42,052 s |

A maior lacuna entre amostras de progresso em `persistent` foi de 23,983 s na C29 e 23,880 s na C30. As duas usaram duas instâncias de player nesse caso. Em seis trocas com correspondência no ensaio da C30, os desvios amostrados foram de +18 a +416 ms. Filmes e séries com a falha transitória programada continuaram com uma instância. Os resultados não sustentam encurtar o orçamento global de espera. Uma antecipação mal sincronizada pode gastar a tentativa antes de a mídia estar disponível.

### Tempo até áudio e vídeo voltarem a avançar

A [primeira série](C30/validacao/primeira/pares.json) teve 18 pares na ordem C29, C30, C30, C29. A C30 levou menos tempo em 10 pares. A mediana das diferenças foi −66 ms e a do maior contador de descartes foi +2. O laboratório complementar compilou antes das medições e executou a sequência nas duas ordens. As séries ficam separadas porque a preparação dos executores foi diferente.

[72 trocas complementares](C30/validacao/trocas.csv) · [36 pares](C30/validacao/diferencas.csv) · [Estatísticas por ordem](C30/validacao/pares.json)

| Condição | Mediana C29 | Mediana C30 | Mediana da diferença pareada | Pares mais rápidos na C30 |
|---|---:|---:|---:|---:|
| Atraso selecionado, blocos de durações diferentes | 1.606 ms | 1.549,5 ms | −230 ms | 10/12 |
| Sem referência comum | 1.409,5 ms | 1.440,5 ms | +70 ms | 5/12 |
| Mesmos segmentos em janelas diferentes | 1.790 ms | 1.442,5 ms | −185,5 ms | 10/12 |
| Conjunto | 1.580 ms | 1.483 ms | −132,5 ms | 25/36 |

As diferenças individuais variaram de −1.014 a +514 ms. A mediana pareada foi −68,5 ms na primeira ordem e −172 ms na ordem inversa. Sem referência comum, a C30 foi mais lenta na mediana das duas ordens e o recuo amostrado mediano permaneceu em 42,046 s. Um controle C29 com atraso escolhido teve recuo de 5,998 s sem verificação de cena. A C30 teve confirmação em 12 de 12 trocas com atraso e 12 de 12 com segmentos em comum. A amostra não comprova que o recuo eventual tenha sido eliminado.

O maior contador de quadros descartados por troca aumentou em 16 dos 36 pares, com diferença mediana zero e extremos de −3 e +4. Não há comprovação de ganho geral de fluidez. O decodificador pode ter sido iniciado antes de o observador ser conectado. Houve marca de primeiro quadro em 35 de 36 trocas da C30 e 36 de 36 da C29. As 72 apresentaram progresso conjunto. Não se substituiu o tempo ausente por zero.

**Uma conferência local adicional reprovou.** Em 70 das 72 trocas, o número de pedidos de segmentos lido antes de chamar `stopAndRelease` coincidiu com a contagem posterior. Nas outras duas, o servidor recebeu o segmento 80 após o 79, sem repetição do número. A chegada ocorreu 49 ms após a leitura na C29 e 20 ms na C30, respectivamente 7 e 25 ms antes da notificação de remoção do item. A leitura inicial ocorre antes do cancelamento. Os dados não estabelecem quando o cliente enviou o pedido ou o instante exato do cancelamento de transporte. Não houve chegada registrada depois da notificação. A [checagem](C30/validacao/encerramento.json) continua negativa para igualdade das contagens. Excluindo os dois pares envolvidos, a mediana das diferenças dos outros 34 permaneceu em −132,5 ms. A primeira série teve igualdade em 36 de 36 trocas. Não foi atribuída uma regressão de rede à C30.

O vídeo sintético H.264 tem 1.920 × 1.080 a 24.000/1.001 quadros por segundo, com AAC mono. As amostras ativas consideradas mantiveram resolução e velocidade de 1×. O avanço dos dois contadores durante a reprodução é uma aproximação. Nem o contador nem a primeira posição observada garantem a primeira imagem vista, a ausência de imagens antigas, o instante em que o som saiu no alto-falante ou o sincronismo labial.

## Validação e procedência

- [Controle C29](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/c542a142f0452bb269e8dba6a07e9bc5408b68ba), [implementação](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/8b9c9472c) e [revisão compilada](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/5580e290b41a2222047b56dd9cd063277508ed92) na branch `nuviotv-tv-p755`. A tag `tcl-p755-candidato-30` aponta para a revisão compilada. [O ajuste seguinte](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/6447746785748357f52e634e01ca034891dd3345) alterou somente o workflow e o script de laboratório. A árvore Git de `app` é idêntica.
- Localmente, [96 testes dirigidos FullDebug](C30/validacao/local.json) passaram. A bancada HTTP repetiu [25 condições](C30/validacao/http.json), com 79 pedidos por versão. Comparação com o controle da auditoria C29 confirmou os mesmos códigos HTTP, prazos informados, contagens, bytes, resultados de integridade e ações. Os casos incluem recusas esperadas. Nenhum ganho de latência foi inferido desses tempos.
- [Compilação e testes no GitHub Actions](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50928745921). Foram 4.123 aprovações FullDebug e 600 FullRelease, sem falhas JVM. O teste externo de taxa de quadros com URL real de debrid ficou ignorado em FullDebug. Há sobreposição entre as suítes. Login público e TMDB passaram nas verificações da compilação. A conta pessoal não foi acessada.
- [Android TV principal](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50928719654). Passaram os 84 testes de integração e as 24 etapas de atualização FullDebug x86_64 API 36. As seis combinações de autorização HTTP e DNS mantiveram os perfis, favoritos, progresso e preferências de teste após atualização, reabertura e reinício. [Resultados e hashes](C30/validacao/testes.json).
- A execução principal teve falha no controle C29 em `hole-return`. O último avanço conjunto ocorreu em 5.658 ms. O player deixou de avançar antes da injeção planejada, com zero injeções e sem 404 observado. A causa é desconhecida. Um executor de comparações recebeu sinal de encerramento. O GitHub registrou falha em `repair-A` e `repair-CAAC` e sucesso em `repair-C` e `repair-ACCA`. A execução principal ficou reprovada no conjunto. O controle C29 e as duas ordens de comparação passaram na execução complementar. O [laboratório complementar](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50935265348) isolou o controle e as trocas, manteve a tela ativa no emulador descartável e preparou os dois APKs antes das trocas. Nenhum comando de retomada foi injetado para concluir os casos.
- [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50941215891) e [envio ao GitHub](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50941391055). O único APK assinado v2/v3 contém exclusivamente `armeabi-v7a`. Verificados o certificado da C29, a revisão interna, o alinhamento e as 28 bibliotecas nativas idênticas. O conteúdo das 1100 entradas comparáveis coincidiu antes e depois da assinatura. O APK baixado publicamente coincidiu com o artefato assinado.
- SHA-256 do APK público `9004daf8f4a25c5e158ef6d770b844eb22cbea0630890e9b7eda0123029f3f90`. Certificado SHA-256 `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d`.

As configurações de codecs, buffers, resolução, DNS, TLS e o tratamento de cabeçalhos da C29 foram preservados. Não houve alteração nos demais players ou edições. Os três pontos que ainda exigem dados do aparelho são a continuidade de cena entre relógios diferentes, o comportamento durante um 404 real e a espera audiovisual na troca de fonte.
