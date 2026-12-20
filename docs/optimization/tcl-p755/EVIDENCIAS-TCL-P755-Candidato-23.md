# NuvioTV Plus para TCL P755 • C23 R2

[Baixar o APK ARM32](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-23/NuvioTV-Plus-TCL-P755-Candidato-23.apk) · [Publicação](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-23) · [Recibo e hashes](C23/recibo.json)

## Identidade da distribuição

| Campo | Conferência do download público |
|---|---|
| Variante | FullRelease, exclusivamente `armeabi-v7a`, 72.598.001 bytes |
| Pacote | `com.nuvioplus.tv.tclp755` |
| Versão | `1.2.0-beta.4-tcl-c23` • 1108, após 1107 da C22 |
| Git | `nuviotv-tv-p755` • [2dd8dd569](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/2dd8dd5699ff5ed7f3dd9b85ef04e98368ecb0b2) |
| SHA-256 do APK | `638f2a325437abcef4635730634ae9e5e843c4a31f95e1962534d1aeb6b3a916` |
| SHA-256 do certificado | `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d` |
| GitHub Actions | [FullRelease](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50558163214) · [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50579821090) · [Anexo](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50579910005) |

O APK público coincidiu byte a byte com o artefato assinado. A verificação confirmou assinatura v2 e v3, alinhamento, SDK mínimo 24 e alvo 36, pacote e certificado da C22. As 28 bibliotecas ELF32 ARM coincidem individualmente com a C22 publicada. O conteúdo das 1.100 entradas do pacote, excluídos os arquivos de assinatura, corresponde ao artefato sem assinatura.

## Alterações e limites

A base `9ae376619` tinha a mesma árvore do aplicativo da [C22 publicada](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/7b34494ab2b34dd9db773e0852f7e21b9226249b). O [diff até o APK](https://github.com/maurotrindade77/NuvioTV-Plus-/compare/9ae376619a63ce41dc4bff50db1559c60bcc93f3...2dd8dd5699ff5ed7f3dd9b85ef04e98368ecb0b2) inclui [29 arquivos](C23/arquivos.tsv), 705 adições e 276 remoções, incluindo versões, testes e automação.

A lista inicial, as fontes do vídeo atual e o painel de outro episódio mantêm a ordem configurada dos addons e a sequência interna dos arquivos. A lista acompanha os resultados tardios e mantém o foco pelo identificador da fonte. A primeira linha de filtros contém Áudio e Qualidade. Os cartões distinguem áudio e legenda, preservam os emblemas e o selo Assistindo e exibem o reflexo prateado ao receber foco. O experimento separado de CPU ficou de fora. Esta versão não estabelece redução de CPU nem correção de saltos ou repetições em transmissões ao vivo.

## Resultados

| Verificação | Resultado |
|---|---|
| [JVM por classe](C23/jvm.csv) | GitHub Actions aprovou 4.029 testes FullDebug e os 503 selecionados de FullRelease. A suíte local completa de FullRelease aprovou 4.029. Ambas as suítes completas ignoraram o mesmo teste de MP4 de debrid que exige credenciais reais. Zero falhas nas execuções finais. |
| [Robolectric local](C23/robo.csv) | 12 casos com dados sintéticos, incluindo foco, emblemas, texto ampliado e movimento reduzido. |
| [Seletores](C23/selector.csv) | 48 casos aprovados, seis por configuração, e 168 capturas. As oito configurações combinam 720p e 1080p, texto a 100% e 125%, leitura nos dois sentidos. Cada conjunto de 21 capturas pertence à configuração inteira. |
| [Atualização C22 → C23](C23/upgrade.csv) | Seis etapas aprovadas. Instalação inicial, atualização sobre o mesmo pacote e reabertura com medição ativa e pausada. Preservados três perfis sintéticos, favoritos, recentes, retomadas, preferência HTTP, esquema 2, 10 registros e 11.000 bytes. |
| [Navegação com vídeo](C23/navigation.csv) | Oito casos aprovados. A e B representam C22, C e D representam C23. A e C usam medição ativa. Na C23 a posição avançou 7.474 e 8.229 ms durante os dois percursos, com avanço de áudio e vídeo. Filtrar não acionou consultas extras, sondagens, reconstrução ou troca de fonte. O OK confirmou o episódio e a URL esperados. |

### Falhas investigadas

1. O [primeiro laboratório](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50555781057) mostrou corte na segunda linha a 125%, apesar dos testes funcionais aprovados. O Android aplica escala não linear ao texto. O cartão passou a usar a altura de duas linhas calculada a partir da fonte efetiva. Na [nova execução](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50558170704), a área visível alcançou o fim da segunda linha nas [oito medições](C23/legibilidade.csv). A 125%, foram 62 px em 720p e 94 px em 1080p. [Antes](C23/antes-720p.png) · [Depois](C23/depois-720p.png)
2. As duas execuções conjuntas ficaram com falha na verificação do nome do episódio. O teste buscava o nome isolado, e o cartão da C23 reúne nome e descrição no mesmo texto. O [ajuste de instrumentação](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/eee62ddb3323e566fbfa07cf31e7019b065aa60b) identifica o cartão pelo índice da fonte, verifica seu texto, envia OK e exige a reprodução da URL correta. A [repetição](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50577856436) passou nas duas versões com o medidor ligado e desligado. O ajuste posterior ao APK alterou somente o teste e a opção de execução no GitHub Actions.

Os testes Android usaram o emulador Android TV API 36, FullDebug x86_64, pacote `com.nuviodebug.com` e mídia sintética. A validação do FullRelease ARM32 foi feita no arquivo distribuído. Não houve instalação física nem medição de fluidez, CPU ou qualidade audiovisual na TCL P755 ou na Multilaser.

## Conferência reproduzível

Na raiz do projeto, com o SDK Android e o APK baixado, execute os comandos abaixo. O laboratório Android usa o workflow `pr-full-debug-build.yml` com `tcl_android_fixtures_only=true` e `tcl_lab_stage=sources` na branch de testes. O estágio `navigation` repete somente os testes de reprodução a partir de `eee62ddb3`.

```bash
./gradlew -PtclUnsignedRelease=true :app:compileFullDebugAndroidTestKotlin :app:testFullReleaseUnitTest
apk=NuvioTV-Plus-TCL-P755-Candidato-23.apk
bt="$ANDROID_HOME/build-tools/35.0.0"
sha256sum "$apk"
"$bt/apksigner" verify --verbose --print-certs "$apk"
"$bt/zipalign" -c -P 16 4 "$apk"
"$bt/aapt2" dump badging "$apk" | grep -E 'package:|SdkVersion|native-code:'
python3 scripts/verify_tcl_arm32.py "$apk"
unzip -p "$apk" '*version-control-info.textproto'
```

## Teste físico pendente

1. Na TCL P755 com C22, anote o perfil, os favoritos e a retomada. Instale por cima sem limpar os dados. Se o Android pedir desinstalação, pare e confira o pacote e o certificado. Na Multilaser, confirme antes o suporte a ARM32 e Android 7 ou superior.
2. Confira dados e retomada após reabrir. Nas três telas, percorra os addons, combine filtros, limpe e volte. Repita com fonte ampliada e descrição longa. Confira se o foco permanece no mesmo arquivo quando surgirem novos resultados.
3. Durante um episódio, navegue sem confirmar. Confira som e imagem até pressionar OK. Confirme se iniciou o arquivo escolhido. Em um canal ao vivo, anote horário, identificação da sessão e ocorrência de saltos ou repetições para comparação, sem incluir credenciais ou URLs privadas.
