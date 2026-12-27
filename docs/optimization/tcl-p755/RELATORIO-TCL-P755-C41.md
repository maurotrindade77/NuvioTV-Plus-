# TCL P755 · C41 · Continuidade em trocas HLS

[APK assinado](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-41/NuvioTV-Plus-TCL-P755-Candidato-41.apk) · [Notas da candidata](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-41) · [Implementação e roteiro de TV](C41/README.md) · [Evidências e reprodução](C41/validacao/README.md)

**A C41 consegue começar a leitura antes da cena na volta quando há pré-verificação válida. Ainda pode repetir ou adiantar a programação sem essa prova.** O laboratório separou esses caminhos. Não houve teste em uma P755 física nesta entrega.

## Retorno com equivalência

O [teste isolado no Android](C41/validacao/retorno-android.txt) usa o ExoPlayer com mídia local. Ele fornece a evidência de uma pré-verificação e observa as requisições efetivas do player. As cinco primeiras foram os segmentos 55 a 59. Com os bytes completos o player ficou pronto em 15.322 ms da janela. Esse número é a **posição** na mídia. Ao simular a expiração no quinto segmento, o player ficou pronto na posição padrão da transmissão. O ensaio usa um relógio controlado e mede o player preparado, sem reproduzir no televisor.

Na [rodada HTTPS local](C41/validacao/retornos.csv), 26 das 32 tentativas chegaram ao alvo calculado, inclusive nos quatro casos de atualização da playlist. As quatro alterações de conteúdo resultaram em rejeição. Houve uma captura ausente de propósito e uma consulta a frio que excedeu o prazo de 1.600 ms. As seis tentativas sem prova não autorizaram ajuste. Esse laboratório exercita o leitor e o verificador com rede local. Os resultados dependem da carga e não estimam uma taxa de sucesso em provedores reais.

Na [repetição](C41/validacao/replica.csv), as 27 tentativas com captura e mídia íntegra chegaram ao alvo dentro do prazo. As quatro alterações de conteúdo e a captura ausente continuaram bloqueadas.

## Trocas no emulador

Foram [98 trocas com marcadores sintéticos](C41/validacao/cenas.csv), 49 por versão. O sinal negativo indica repetição visual. O positivo indica avanço. As linhas com 12 observações por versão usam medianas das ordens ACCA e CAAC, com A para a C40 e C para a C41. Os retornos longos são observações individuais.

| Cenário | Casos por versão | C40 | C41 |
| --- | ---: | ---: | ---: |
| Ida sem margem, joint-healthy | 12 | −41,58 s | −41,44 s |
| Ida com atraso deliberado, ab-delayed | 12 | +0,86 s | +0,75 s |
| Trecho compartilhado, ab-shared | 12 | +0,77 s | +0,71 s |
| Limite anterior, ab-prior | 4 | −3,17 s | −3,42 s |
| Retorno B → A sem pré-verificação, ba | 1 | +36,62 s | +36,20 s |
| Retorno A → B → A sem pré-verificação, aba | 1 | +49,13 s | +44,88 s |

Os casos longos acionam a seleção diretamente pelo ensaio de produção, sem a confirmação prévia do painel. Na C41, os registros de volta indicaram `open=NONE` e `reverse=NO_UNIQUE_GROUP`. O leitor usou o padrão ao vivo. No controle positivo separado `ba-proof`, houve verificação durante a carga e o salto visual foi de +0,29 s na C41. O passo a passo do teste isolado de retorno não ocorreu nas duas voltas longas.

As duas versões verificaram 24 de 24 trocas dos conjuntos ab-delayed e ab-shared. Também houve resultados piores em alguns indicadores. Em ab-delayed, a mediana até áudio e vídeo progredirem juntos subiu de 2,67 s para 2,96 s. No limite anterior, o recuo mediano aumentou 0,25 s. Uma rodada não permite atribuir essas diferenças à versão. Não se deve prometer ganho geral de velocidade.

O comando **Pular trecho repetido** depende de prova válida e reserva suficiente. Na ida sem margem, a posição antiga pode ficar perto demais do fim publicado ou sair da janela antes de ser comprovada. Nesse caso não aparece o comando. A C41 mantém o aviso e a opção de voltar quando disponíveis.

## Integridade da entrega

- [Compilação e testes](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52124333330) da revisão `80cccdcc1cb17b420ff0b27d84edd863d68eb6fe`. Passaram 4.247 testes Debug e 870 Release. Um teste Debug com URL externa foi ignorado.
- [Laboratório Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52124352227) com 17 trabalhos aprovados, 97 testes de interface e seis atualizações com reinício. Nos seis casos, o registro de saída foi `NONE`. O ensaio adicional de retorno ocorreu depois das medições.
- [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52129737155) e [anexo da candidata](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52129909444). Pacote `com.nuvioplus.tv.tclp755`, código 1126, v2 e v3, mesmo certificado e mesmas 28 bibliotecas ARM32 da C40. As 1.100 entradas originais conferem. O [download público](C41/validacao/publicacao.json) coincidiu byte a byte com o APK assinado.
- SHA-256 do APK de 72.790.513 bytes `84d91de09a4b851dbca26226226177582c24481874e9fa5559ae77470b5b0b58`.
