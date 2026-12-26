# C36 para a TCL P755

[Baixar o APK assinado](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-36/NuvioTV-Plus-TCL-P755-Candidato-36.apk) · [Prévia no GitHub](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-36) · [Revisão compilada](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/e83b2ca55729b12136fc481686995fc6bca2b6ef)

A C36 corrige um pedido de Play que podia ficar pendente e passa a acompanhar o início do episódio até confirmar que o tempo de reprodução avança. Se o Media3 estiver pronto e parado, a prioridade é recuperar a mesma fonte. O ensaio do controlador reproduziu o problema do comando tardio. Ainda falta confirmar na TCL se ele explica a tela preta relatada.

A prévia `1.2.0-beta.4-tcl-c36`, código 1121, foi compilada na branch `nuviotv-tv-p755`. A versão de referência é a [C35](RELATORIO-TCL-P755-C35.md), código 1120. A tag aponta para o código compilado. Os resultados foram adicionados à branch após a publicação.

## O que mudou na passagem de episódio

Na gravação da C35, o cartão do próximo episódio exibia uma opção de reprodução durante a contagem regressiva. O cartão identifica a escolha feita pelo seletor. Para confirmar o início, é preciso observar como o player reage depois da troca. Sem o diagnóstico daquela sessão, não dá para determinar se houve falha de rede, do arquivo, do decodificador ou da saída de vídeo.

O ensaio local da C35 mostrou um problema específico. Com o player pronto e sem confirmação do primeiro quadro, ao pausar e retomar depois do temporizador de 12 s, o pedido podia ficar pendente até um novo evento. Na C36, o comando de retomada pode chamar Play imediatamente nesse estado, com faixa de vídeo e duração conhecida. A ação respeita a pausa voluntária, o segundo plano, a supressão pelo sistema, a navegação e os erros ativos.

O cartão agora informa “Fonte selecionada” durante a contagem. Ao trocar de episódio pelo fluxo HTTP, o controle deixa de exibir o estado de reprodução do episódio anterior. A C36 conserva o seletor, o reaproveitamento de fontes, os marcadores e as regras de introdução, pós-créditos e próximo episódio.

### Supervisão de abertura

* A supervisão começa após a preparação do episódio remoto no Media3. Ela acompanha também a abertura direta para permitir compará-la com a passagem automática. A amostragem é de 500 ms e termina ao confirmar o início. Não cobre a resolução da fonte antes da preparação.
* Para confirmar progresso, exige o primeiro quadro informado pelo player ou presumido no modo túnel e pelo menos dois avanços consecutivos de posição, somando 250 ms ou mais no estado pronto. Um salto de busca, uma troca de item ou uma lacuna de amostragem superior a 2,5 s reinicia a observação. Os contadores não garantem imagem visível nem sincronismo físico.
* Quando o Media3 indica reprodução ativa e pronta, 12 s sem avanço da posição ou dos contadores de áudio e vídeo permitem uma única reconstrução automática na mesma fonte. Ela reutiliza endereço e cabeçalhos, preserva as preferências de faixa e dá prioridade à posição de retomada que estiver pendente. A reconstrução pode causar uma breve interrupção. Ela não faz uma pesquisa paralela de fontes.
* Se a abertura continuar carregando sem primeiro quadro e sem avanço dos dados, a supervisão respeita o maior entre 12 s e o prazo de abertura configurado. Após a tentativa na mesma fonte, só admite uma troca automática no carregamento sem quadro, se a seleção automática e as regras de fallback existentes a permitirem. Uma fonte escolhida à mão não é descartada por essa regra.
* No estado pronto, se a falha persistir após a única reconstrução, o usuário pode aguardar, repetir, escolher fontes ou voltar. Se houver sinais parciais contínuos de saída ou de carga sem confirmação, o diálogo pode aparecer ao atingir o maior entre 24 s e duas vezes o prazo considerado. Uma recuperação espontânea com progresso fecha a escolha. O prazo informado pelo servidor impede nova abertura durante a espera.
* Uma pausa, prévia de busca ou comando manual interrompe a contagem. O monitor confere player, tentativa, perfil, episódio e geração da permissão HTTP. A substituição da sessão invalida as ações pendentes. Transmissões ao vivo, itens dinâmicos, MPV, endereços locais de loopback, extras de disco e reprodução em grupo seguem seus caminhos próprios. O monitor de carregamento após o primeiro quadro continua separado.

### Evidências a procurar

Com a coleta local habilitada, os marcadores abaixo permitem localizar a última etapa atingida. Os novos registros incluem posição e reserva em milissegundos, sem gravar o endereço da mídia ou seus cabeçalhos.

| Marcador após EPISODE | Leitura |
|---|---|
| NEXT_SELECTED ou SELECTED | A preparação da fonte foi acionada pela passagem de episódio ou por outra abertura. |
| MEDIA_READY | O monitor observou o estado pronto. |
| FRAME ou FRAME_ASSUMED | O player notificou o primeiro quadro ou o modo túnel o presumiu. |
| PROGRESS | A posição avançou de forma sustentada na abertura. |
| CLOCK_WAIT ou LOADING | A abertura ainda não foi confirmada na observação de 5 s. |
| SAME_SOURCE ou USER_REOPEN | O aplicativo iniciou uma reconstrução automática ou recebeu um pedido manual. |
| CHOICE ou WAIT | A interface ofereceu uma decisão ou continuou aguardando. |
| FALLBACK_REQUESTED | O fluxo de busca por alternativa foi acionado. O registro por si só não confirma uma troca. |

## Como conferir na TCL P755

1. Instale por cima da C35, mantendo o perfil e a configuração atual. Confira os valores de buffer de 15 s e 45 s, início de 5 s, retomada de 3 s, histórico de 0 s e gestão de memória ativa se esses ainda forem os ajustes em uso. Não é preciso redefini-los para o teste.
2. Abra o episódio de destino diretamente e depois repita pela passagem do episódio anterior, com o mesmo add-on e opção de fonte. Observe o cartão, a imagem, o som e o avanço do tempo. Confira também a introdução e os créditos.
3. Em uma abertura lenta, faça uma pausa voluntária, aguarde mais de 12 s e depois retome. O aplicativo deve permanecer em pausa até receber o comando. Se a abertura se recuperar sozinha, o diálogo deve desaparecer ao confirmar progresso.
4. Se o problema aparecer, use “Marcar problema” antes de sair quando os controles estiverem disponíveis. Guarde os diagnósticos de tentativas e o log avançado da sessão. Ao compartilhar, oculte nomes, endereços e credenciais.
5. Confira também um canal ao vivo e uma troca manual de fonte. A política da C35 de priorizar a mesma fonte após falha de playlist continua independente do monitor de episódios.

## Testes da C36

| Ambiente | Resultado |
|---|---|
| FullDebug JVM | 4.212 aprovações. O teste de detecção da taxa de quadros que depende de uma URL externa de MP4 continuou ignorado. |
| FullRelease JVM | 821 aprovações na seleção da distribuição, sem omissão. |
| Cobertura em relação à C35 | As 4.203 aprovações em Debug e 812 em Release foram encontradas pelo nome. Cada variante acrescentou os mesmos nove casos da C36. |
| Android TV no emulador x86_64, API 36 | 84 testes da suíte principal e oito de interface aprovados após repetição do trabalho afetado. |
| Atualização sobre a C35 | Seis combinações entre as três políticas HTTP e dois estados da medição. Foram verificadas 24 etapas com três perfis, incluindo reabertura e reinício. |

Os nove testes incluem comandos de Play e pausa antes e depois do temporizador, posição parada com e sem primeiro quadro, progresso sustentado, variações mínimas do relógio, busca, sinais parciais de saída, prazo de carga, orçamento de reabertura e integração com o controlador simulado. Um ensaio local adicional confirmou o descarte de uma ação antiga após aguardar, a espera pedida pelo servidor e a interrupção da contagem por prévia de busca, supressão ou seleção manual. Esse ensaio adicional não entra nos totais do GitHub.

O [primeiro trabalho JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51881037519/attempts/1) ficou sem memória no processo de testes de sincronização de legendas e foi cancelado. A repetição inicial foi substituída pela [revisão final](https://github.com/maurotrindade77/NuvioTV-Plus-/compare/a1cee98ec6ef0026c0f2326f107c755c4348a0be...e83b2ca55729b12136fc481686995fc6bca2b6ef). A única alteração entre elas destina 1,5 GiB ao processo de testes JVM da distribuição TCL e faz o processo encerrar se a memória esgotar. Não muda os recursos usados pelo APK no televisor.

O teste de recentes passou no [primeiro laboratório](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51881058350). Na [primeira tentativa da revisão final](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51886172862/attempts/1), a primeira leitura não encontrou a visita do canal em 12 s, antes de injetar a falha HTTP. A repetição no mesmo commit, sem alterar o prazo, passou. O sinal de reprodução e a escrita assíncrona no armazenamento do perfil são operações distintas. Os registros não permitem determinar por que a visita não ficou disponível naquele ensaio. A ocorrência continua documentada em [repetição](C36/validacao/repeticao.json).

## Controle da reprodução ao vivo

Os ensaios usam mídia sintética e FullDebug. Não acessam os serviços reais nem verificam saída de imagem e áudio na TCL ARM32. As comparações abaixo medem intervalos diferentes.

| Medida | Laboratório inicial | Laboratório da revisão final |
|---|---:|---:|
| Mediana das diferenças de tempo até áudio e vídeo avançarem, C36 menos C35, 36 pares por rodada | +16 ms | −14 ms |
| Pares em que a C36 demorou mais | 18 de 36 | 17 de 36 |
| Trecho ausente, primeira falha fatal até progresso na C35 | 18,655 s | 23,503 s |
| Trecho ausente, primeira falha fatal até progresso na C36 | 23,424 s | 18,469 s |

A diferença de 4,769 s a mais para a candidata no primeiro ensaio se inverteu na segunda rodada. A terceira espera programada para nova tentativa variou entre 10 s e 15 s conforme a referência da playlist. A política de recuperação de segmentos é comum às duas versões. A variação não permite afirmar ganho ou regressão sistemática. Na rodada final, as diferenças individuais dos 36 pares foram de −1,343 s a +2,213 s.

Com atraso manual ou trecho compartilhado, a C36 não recuou mais de 1 s em nenhum dos 24 pares da rodada final. Em dois houve avanço um pouco acima de 1 s. Sem um trecho que permita relacionar as duas janelas, o recuo mediano do marcador foi de 41,846 s na C35 e de 41,813 s na C36. A posição relativa à borda ao vivo pode ser preservada sem preservar a mesma cena. Essa limitação anterior permanece.

Na C36, os 19 cenários principais e os 12 prolongados passaram na verificação estrita. Na C35, faltou identificar a resolução em uma amostra de cada um dos cenários de falha persistente e de lacuna sinalizada. Na simulação de playlist atrasada na C35, a captura acabou durante a segunda espera, depois de pelo menos 639 ms. O fim dessa espera é desconhecido. Os relatórios comparativos usam o modo descritivo para conservar as lacunas. A janela normal não apresentou espera pós-início em nenhuma das versões.

[Resultados JVM, TV e atualização](C36/validacao/results.json) · [Cobertura](C36/validacao/cobertura.json) · [Pares](C36/validacao/diferencas.csv) · [Continuidade](C36/validacao/continuidade.json) · [Recuperação](C36/validacao/recuperacao.json) · [Contraprova](C36/validacao/contraprova.json) · [Amostras](C36/validacao/qualidade.json) · [Ensaios prolongados](C36/validacao/prolongado.json)

## Publicação e verificação

[Compilação](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51886157299) · [Android TV](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51886172862) · [Assinatura](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51894060636) · [Anexo](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51894186433)

O APK público tem 72.737.265 bytes. A verificação do pacote `com.nuvioplus.tv.tclp755` confirmou o mesmo certificado da C35, assinaturas v2 e v3 e as mesmas 28 bibliotecas ARM32. As 1.100 entradas de conteúdo conferidas antes e depois da assinatura coincidiram. Após a publicação, o arquivo baixado pelo endereço público coincidiu byte a byte com o APK assinado. A verificação do IntroDB no APK minificado também passou.

**SHA-256 do APK público**

`2ea43d3354d7aad1beb2eaaf5776dc761ffcc336bf78f999e83b902801d40328`

[Recibo](C36/validacao/recibo.json) · [Publicação](C36/validacao/publicacao.json) · [Verificador](C36/validacao/conferir.py) · [Artefatos de teste e distribuição](C36/validacao/artefatos.tsv)

Para repetir a conferência dos APKs públicos com Python 3.11 ou posterior, JDK 17 e Android Build Tools 35.0.0, execute na raiz do projeto com os arquivos das duas prévias no diretório atual.

```bash
python3 docs/optimization/tcl-p755/C36/validacao/conferir.py \
  "$ANDROID_HOME/build-tools/35.0.0" \
  NuvioTV-Plus-TCL-P755-Candidato-35.apk \
  NuvioTV-Plus-TCL-P755-Candidato-36.apk \
  --receipt docs/optimization/tcl-p755/C36/validacao/recibo.json
```

O verificador aceita ainda o argumento opcional `--unsigned` com o APK anterior à assinatura para repetir a comparação das entradas. O índice TSV contém hashes dos arquivos ZIP do Actions, cuja retenção é temporária. Não foram incluídas gravações pessoais, links de mídia ou credenciais.
