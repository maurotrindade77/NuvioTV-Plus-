# NuvioTV Plus C12 · evidências

O C11A publicado, `932a83d46e085122baa77585f155c5faa33566f5`, serviu como referência de comportamento. A branch `nuviotv-tv-p755` partiu de `206f8518511e4fcfacd6735566df65a5be50ae55`, com o mesmo código de produção do C11A. A revisão do C12 é `de001fae42d11f50e496ab3fbe81eca4f7315ba6`. [C11A publicado](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-11a) · [Commit do C12](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/de001fae42d11f50e496ab3fbe81eca4f7315ba6)

## APK de teste publicado

O FullRelease universal `1.2.0-beta.4-tcl-c12` (`1097`) foi assinado no ambiente protegido `tcl-p755-signing` do GitHub Actions com o mesmo certificado do C10/C11A. A release de teste contém um único APK. Após baixar pelo link público, foram verificados o SHA-256, a assinatura, o pacote, o alinhamento, as quatro arquiteturas e o commit embutido. O digest é `3ee150962b40da7e53de778c4db480c476b0ae566c5bc424ce5e8f92d3c40516`. [Download](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-12/NuvioTV-Plus-TCL-P755-Candidato-12.apk) · [Release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-12) · [Assinatura](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48338384837) · [Upload](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48338650777)

A primeira tentativa do job de upload recebeu HTTP 503 ao baixar o artefato assinado. A segunda anexou o mesmo arquivo ao rascunho. O C11 e o C11A conservaram os APKs publicados.

## Mudanças

- `EpisodesSidePanel.kt` projeta por add-on, idioma e resolução a lista original do episódio de destino. O estado de idioma e resolução pertence à tela e reinicia ao trocar de episódio. Limpar mantém o add-on ativo. Autoplay e fallback continuam recebendo a lista original.
- `ManualStreamFilterRow.kt`, `StreamComponents.kt` e `StreamScreen.kt` aplicam os chips e os cartões às três telas. A seleção e o foco coexistem, o cartão focado mantém a geometria e a indicação **Assistindo** identifica a fonte atual.
- `LivePlaybackTrace.kt` aproveita eventos e amostras do ExoPlayer. O registro local distingue tentativas, pausas, rebuffer, sinais de vídeo e relógio de áudio, carga, seleção de faixas, erros e ações de renovação. Mede posição e buffer à frente. As amostras periódicas têm limite separado dos incidentes. Cada perfil guarda a última sessão, consultável em **Configurações → Reprodução → Diagnóstico da reprodução ao vivo**. As entradas omitem endereços e credenciais. A sincronização de preferências exclui esse registro.
- `app/build.gradle.kts` identifica o FullRelease TCL universal como `1.2.0-beta.4-tcl-c12` (`1097`). Os valores de buffer, o DNS, a política HTTP/HTTPS, as opções padrão de memória e a lógica de recuperação do C11A foram preservados.

## Validação

- Cloud local. Compilação de `:app:compileFullDebugAndroidTestKotlin` e 10 testes JVM dirigidos passaram. Três cobriram o registro local, incluindo duração, troca de tentativa, retenção e sinais desconhecidos quando o motor indica reprodução. Cinco cobriram a classificação dos filtros. Dois cobriram a projeção e o fallback, inclusive acima da primeira página.
- GitHub Actions JVM. Passaram 3.906 casos FullDebug e 368 FullRelease. Um caso FullDebug foi ignorado, e as duas variantes terminaram sem falhas. O APK universal minificado saiu do mesmo commit das provas Android. [Build](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48331065990) · [Relatório JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48331065990/artifacts/16302725862)
- GitHub Actions Android TV API 36 com KVM. Os 15 testes instrumentados passaram e nenhum foi ignorado. A execução mede os resultados no app e usa mídia, tempos e add-ons de teste controlados. O Cloud local reportou falta de KVM e o ADB local estava sem dispositivos. [Execução](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48331065669) · [XML, logs e PNGs](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48331065669/artifacts/16300638770)
- Lista inicial e painéis no player. As provas D-pad confirmaram seleção, foco, navegação vertical e horizontal, resultados tardios, habilitação dos filtros vazios e limpeza. O foco de um cartão foi medido antes e depois no painel atual, com os mesmos limites. O teste do episódio conferiu combinação Dublado e 1080p, contagens, estado vazio, limpeza pelo add-on ativo, foco preservado e troca de episódio.
- Reprodução durante a interação. Abrir as fontes do outro episódio deu uma consulta. Filtrar e limpar registrou zero consultas, zero sondagens, mesma instância e geração do player, mesma mídia e intenção de reprodução. O episódio de destino iniciou após confirmar uma fonte. No painel atual, houve 108 fontes, 105 correspondências e página de 100, com zero consultas ou sondagens adicionais e mesmo player.
- Diagnóstico em live. Uma resposta de mídia atrasada em 6 segundos provocou rebuffer e retomada na mesma instância, com zero consultas de renovação. O registro fechou ao sair e mostrou o início e o fim do rebuffer na tentativa correta. O teste de fim inesperado manteve uma consulta dirigida para dois avisos. O cenário em que faltam sinais de saída foi simulado na JVM. A cor da tela e o som na saída física exigem observação na TV.

### Capturas instrumentadas

Os três PNGs originais são decodificáveis em 1920 × 1080. As capturas usam dados de teste. O painel atual mostra um cartão em foco e outro marcado como **Playing**. As capturas da lista inicial e do episódio mostram foco e seleção no mesmo chip.

- [Lista inicial](C12-fontes-iniciais.png)
- [Trocar fontes](C12-trocar-fontes.png)
- [Opções de Fontes do episódio](C12-fontes-episodio.png)

## Campo

- **TCL P755**. Testar as três telas e a legibilidade, ESPN com BestCine VIP e FênixTV VIP, SporTV com BestCine VIP além do marco de 30 minutos e uma sessão de Telecine Pipoca comparável a 2 h 11 min. Se houver tela cinza, testar a recuperação por OK em uma fonte antes de voltar à coleção.
- **Multilaser**. Repetir as três telas, ESPN e SporTV com BestCine VIP e FênixTV VIP e Telecine Pipoca com BestCine VIP. Medir tempo e ocorrências por fonte separadamente.

As duas TVs devem usar o mesmo APK e começar pelo buffer padrão. O modo personalizado e a coleta de ocorrências estão no roteiro. [Roteiro de campo](ROTEIRO-TCL-P755-MULTILASER-C12.md)
