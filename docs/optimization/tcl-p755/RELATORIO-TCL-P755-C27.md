# NuvioTV Plus para TCL P755 • C27

[Baixar APK FullRelease ARM32 verificado](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-27/NuvioTV-Plus-TCL-P755-Candidato-27.apk) · [Pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-27) · [Código distribuído](https://github.com/maurotrindade77/NuvioTV-Plus-/tree/b0943a8edb836b53f328e9374063fb41e36d2734)

**Decisão.** Publiquei a C27 como candidata para validação física. Nos três casos em que o servidor sinalizou um retorno breve e entregou o segmento no quarto pedido, a reprodução continuou sem reabertura. Nas cinco trocas lentas com correspondência comprovada, a primeira imagem amostrada durante a reprodução ativa deixou de mostrar a cena de mais de cinco segundos antes. A espera adicional chegou a 2,504 s em uma troca muito lenta. Segmentos permanentemente indisponíveis e fontes sem correspondência segura continuam sendo limites importantes.

## Identidade e entrega

| Item | Verificação |
|---|---|
| Versão | `1.2.0-beta.4-tcl-c27`, código `1112`, anterior `1111` |
| Pacote | `com.nuvioplus.tv.tclp755`, igual ao da [C26](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-26) |
| Variante | FullRelease, apenas `armeabi-v7a`, sem depuração, SDK mínimo 24, alvo 36 |
| Origem | Branch `nuviotv-tv-p755`, tag `tcl-p755-candidato-27` |
| Revisão embutida | `b0943a8edb836b53f328e9374063fb41e36d2734` |
| APK público | 72.626.673 bytes, ID de arquivo 915873823 |
| SHA-256 do APK | `e5b9977043f307bb688d87594e4b76c3d39709637efcc9f5bb6274e966e115b9` |
| SHA-256 do certificado | `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d` |

O APK foi compilado e assinado no GitHub Actions. Comparei o arquivo público baixado pelo link direto com o artefato assinado e o anexo de pré-publicação. Os três arquivos foram idênticos na comparação binária e no SHA-256. As 1.100 entradas de conteúdo do APK original foram preservadas após a assinatura. A verificação com Build Tools 35.0.0 confirmou um único signatário, assinaturas v2 e v3, alinhamento e o mesmo certificado da C26. As 28 bibliotecas ELF32 ARM têm os mesmos caminhos e hashes da C26. Esses resultados permitem a atualização sobre o pacote publicado da C26, mantendo a instalação e os dados.

[Comparativo dirigido](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50799255208) · [Regressão e atualização](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50799376455) · [Compilação e testes](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50799449430) · [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50805321686) · [Anexo verificado](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50805660305) · [Registro dos trabalhos](C27/validacao/data/actions.csv)

## Recuperação de segmento

A nova oportunidade ocorre dentro da mesma carga, antes de entregar qualquer amostra ao extrator. O [leitor HTTP](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsRepairDataSource.kt) conserva o GET e os parâmetros da fonte. O [controle de recuperação](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsSegmentRepair.kt) autoriza no máximo um quarto GET, após três respostas 404 diretas, para um objeto completo e ainda elegível. Não há sondagem em paralelo.

- O terceiro 404 precisa indicar uma espera curta inequívoca de 1 a 8 segundos, ou uma publicação ao vivo mais nova já deve ter chegado durante o terceiro pedido. Esta segunda condição não se aplica à lista VOD fechada. Uma indicação de prazo ou uma nova publicação apenas permite tentar. A recuperação exige receber a mídia pelo próprio GET.
- São verificados identidade, linha do tempo, autorização da tentativa, velocidade e reserva restante, com margem para o transporte. Uma ordem de cancelamento invalida a tentativa e acorda a espera. Não se altera o ponto de reprodução para saltar o trecho.
- O prazo de uma instrução válida de uma resposta adicional é associado ao erro correspondente, por referência fraca, usando o relógio monotônico. Se o erro chegar à [recuperação da sessão](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/PlaybackSourceRenewal.kt), aplica-se o tempo ainda devido. O cálculo não começa de novo quando acaba o buffer. Nos [dez pares HTTP locais](C27/validacao/data/comparacao-http.csv), os cinco prazos omitidos na C26 chegaram ao leitor de saída na C27. Códigos e número de pedidos foram iguais em cada par.

### Contraprovas no Android TV

Usei o mesmo servidor sintético nas duas versões. Em três cenários ele negou o segmento três vezes, enviou `Retry-After: 1` na segunda e terceira respostas e permitiu o quarto pedido. Cada versão executou cada condição uma vez. A reserva é a última leitura disponível ao iniciar o pedido no servidor. Os relógios são relativos à execução. Uma variação no instante em que o player solicita os dados pode mudar qual segmento ao vivo o servidor escolhe para a falha.

| Programa | Erros 2004 na C26 → C27 | Reserva no quarto pedido da C26 → C27 | Maior intervalo entre avanços conjuntos na C26 → C27 |
|---|---:|---:|---:|
| Canal ao vivo | 1 → 0 | 0 → 19,046 s | 3,080 → 0,349 s |
| Filme | 1 → 0 | 0 → 46,496 s | 5,509 → 0,309 s |
| Série | 1 → 0 | 0 → 46,355 s | 5,178 → 0,244 s |

A C26 recuperou os trechos após reabrir. A C27 continuou na tentativa original nos três cenários. Houve 110, 109 e 113 amostras de imagem dentro dos trechos recuperados, respectivamente. Isso não conta cada quadro exibido. No canal, o bloco escolhido pelo servidor foi o 70 no controle e o 75 na candidata. Nos dois VOD foi o 20 em ambas.

| Controle negativo ou de compatibilidade | C26 | C27 |
|---|---|---|
| Retorno do bloco no terceiro pedido | Sem erro fatal | Sem erro fatal |
| Retorno apenas no quarto, sem uma nova indicação válida | 1 erro fatal | 1 erro fatal |
| Mídia que permanece ausente apesar da instrução de espera | 3 erros fatais, 5 pedidos | 3 erros fatais, 6 pedidos |

A última linha inclui os pedidos após novas preparações. O custo foi um GET adicional sem benefício quando a origem continuou indisponível. O maior intervalo de progresso ficou em 24,622 s e 24,613 s, respectivamente. Recusar tentativas sem limite e não simular `EXT-X-GAP` evita decidir pelo usuário que um trecho recuperável pode ser descartado.

[Segmentos](C27/validacao/data/segmentos.csv) · [Reaberturas](C27/validacao/data/reaberturas.csv) · [Eventos de rede e reprodução](C27/validacao/data/eventos.csv)

## Troca de fontes ao vivo

A regra nova só intervém na entrada com prova de sobreposição de blocos TS após atraso deliberado. O [leitor de sobreposição](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsLiveOverlap.kt) precisa identificar uma divisão possível do bloco com margem publicada para continuar. O [controle de início](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsProofStart.kt) acompanha o avanço da leitura que já está ocorrendo. O prazo total de 4,2 s e o limite de 2,05 s sem progresso relevante são limites de admissão a partir da primeira possibilidade de início, reavaliados nas consultas do Media3. Não são deslocamentos da posição nem um tempo máximo para toda a troca. A decisão é única, sem nova espera em rebuffering. O modo de reprodução em túnel mantém o controlador original.

O [controlador de reprodução](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerRuntimeControllerInitialization.kt) conserva a tela de carregamento já habilitada durante a apresentação provisória. Uma confirmação tardia não cria uma segunda busca em plena reprodução. O código não altera resolução, velocidade, trilhas, parâmetros do decodificador nem tamanho de buffer.

### Mesma mídia, entrega controlada

O servidor liberou o bloco 55 em remessas de até 510.000 bytes com intervalos de 700 ms ou 1.750 ms. As cinco trocas abaixo não tinham uma indicação artificial de início. Cada célula de erro compara a primeira imagem válida da superfície com reprodução ativa em B à posição de A no comando. Valores negativos indicam imagem anterior. Valores positivos incluem o avanço entre o início e a leitura. A medição não comprova perda ou exibição integral de quadros.

| Transferência | Erro C26 | Erro C27 | Ativação C26 | Ativação C27 |
|---|---:|---:|---:|---:|
| Lenta 1 | −5,386 s | +0,394 s | 2,985 s | 3,322 s |
| Lenta 2 | −5,613 s | +0,172 s | 2,830 s | 3,002 s |
| Lenta 3 | −5,547 s | +0,413 s | 2,954 s | 3,051 s |
| Muito lenta 1 | −5,786 s | +0,379 s | 2,697 s | 5,201 s |
| Muito lenta 2 | −5,505 s | +0,471 s | 3,289 s | 5,143 s |

Em cinco de cinco trocas da candidata, o destino de busca coincidiu com a cena calculada pelo gerador, ajustada à posição realmente passada ao comando. No controle, o recuo apareceu nas cinco. O custo observado de preparação adicional foi de 97 a 337 ms nas três lentas e de 1,854 a 2,504 s nas muito lentas. Essas diferenças incluem a variabilidade de máquinas distintas.

A superfície do vídeo ainda pode conter uma imagem provisória. A tela composta da C27 teve 19 leituras válidas nas cinco trocas, nenhuma mais de um segundo atrás. Uma troca muito lenta não teve leitura legível da tela na janela de coleta de 5,5 s e outra teve apenas uma. Todas as cinco tiveram leitura da superfície em reprodução ativa. Não se pode garantir ausência de imagem antiga entre as amostras.

**Limite mantido.** Sem correspondência comprovada junto à borda ao vivo, o cenário `joint-healthy` ainda apresentou recuo de 42,224 s na C26 e 41,914 s na C27. A investigação mostrou que impor o ponto calculado perto da borda podia esgotar a reserva. A C27 não adiciona uma compensação fixa nem impõe um salto para o fim. Um comando explícito posterior para 65 s foi registrado em B.

[Posições por troca](C27/validacao/data/trocas.csv) · [Tela e superfície](C27/validacao/data/tela.csv) · [Investigação e alternativas descartadas](INVESTIGACAO-TCL-P755-C27.md)

## Regressão, dados e limites

Na comparação ampliada, o grupo A executou a C26 e o grupo C executou a C27. Os 14 casos de cada lado incluem troca de fonte, fluxos normais, falhas injetadas, filme, série, reserva curta e repetição do erro. Na troca com falha de segmento posterior (`ab-delayed-late`), o primeiro desvio em reprodução ativa foi de +664 ms na C26 e +355 ms na C27, sem erro fatal. Na C27, a primeira imagem amostrada na superfície durante a preparação estava 9,196 s atrás. Essa observação explica por que é importante distinguir a superfície interna da imagem efetivamente visível. O ensaio de indisponibilidade persistente continuou com três erros 2004 por versão e cerca de 24 s sem progresso conjunto. O recuo do caso `joint-healthy` reapareceu nesta bateria independente, com 41,043 s na C26 e 42,341 s na C27.

| Dados dos três grupos de ensaios | C26 | C27 |
|---|---:|---:|
| Execuções observadas | 32 | 32 |
| Respostas 404 de segmento registradas | 38 | 42 |
| Erros 2004 que encerraram uma tentativa | 10 | 7 |
| Execuções encerradas em erro terminal | 0 | 0 |
| Resolução e velocidade nas amostras de reprodução | 1920 × 1080 a 1× | 1920 × 1080 a 1× |

A contagem de 404 aumentou. Uma nova tentativa custa uma requisição e parte dos cenários depende do instante de carga e da janela disponível. O total inclui as reaberturas. A redução de erros fatais ficou concentrada nos três casos de retorno com indicação. A contagem não estima a frequência de incidentes em canais reais. Um erro fatal termina uma tentativa do Media3 e a aplicação pode iniciar outra. Assim, uma sessão pode terminar normalmente mesmo tendo sofrido interrupções.

**Atualização em emulador.** O Android TV API 36 executou seis combinações de política HTTP (permitir, perguntar e bloquear) com o parâmetro de DNS ligado ou desligado. Cada combinação teve preparação da C26 com três perfis, atualização por cima com `adb install -r`, reabertura e reinicialização. As [24 etapas](C27/validacao/data/atualizacao.csv) preservaram os dados sintéticos verificados, incluindo favoritos, recentes, progresso, isolamento dos perfis, preferências e diagnósticos. Este ensaio utilizou FullDebug x86_64. O FullRelease ARM32 foi verificado separadamente por inspeção e comparação dos dois pacotes assinados.

**Teste físico pendente.** Não houve acesso à TCL P755 física ou à transmissão original do SporTV/BestCine. Os testes não identificam a causa dos 404 reais nem demonstram economia de CPU, equivalência de HDR, sincronismo labial, áudio multicanal ou ausência de quadros perdidos na TV. Não alterei o projeto Mobile. Não houve redução forçada de qualidade, troca automática de trilhas ou aumento do buffer.

Para o teste na televisão, mantenha a C26 instalada e abra o APK como atualização. Se o Android recusar, mantenha os dados e a instalação atual. Vale repetir a troca de fonte próxima ao ao vivo e depois de recuar manualmente, observando a cena imediatamente antes e depois, o tempo até voltar o som e a eventual imagem provisória. Em um incidente, anote canal ou título, hora, sessão e tentativa. Os dados úteis são a reserva no erro, pedidos do segmento, reaberturas, erro do Media3 e trilhas ativas. Oculte URLs de mídia, credenciais e identificadores de acesso.

## Método e evidências

- **Laboratório local.** [121 testes selecionados](C27/validacao/data/local.csv) passaram. A [comparação do leitor HTTP](C27/validacao/data/comparacao-http.csv) usa as medições de controle da [investigação inicial](C27/dados/orig.csv) e a [execução da candidata](C27/validacao/data/leitor.csv).
- **GitHub Actions.** [Relatório JVM](C27/validacao/data/jvm.csv) com 4.099 aprovações em FullDebug, 573 em FullRelease, nenhuma falha e um teste ignorado em FullDebug. O teste depende de um arquivo remoto de debrid com acesso autenticado. Os [13 testes novos](C27/validacao/data/testes-c27.csv) passaram nas duas variantes. As contagens por variante incluem repetições e os testes locais não são somados a esse total.
- **Android TV emulado.** Os [seis artefatos](C27/validacao/data/android.csv) usam a mesma referência de mídia sintética. H/K comparam trocas, J/L comparam erros e A/C cobrem regressões. Houve 32 pares, com 32.490 eventos filtrados. O [resumo por execução](C27/validacao/data/execucoes.csv) registra duração, erros, intervalos, contadores por tentativa e velocidade. O tempo entre avanços é uma observação do teste e inclui a cadência de amostragem. As máquinas virtuais, o instante da troca e a janela disponível podem variar entre versões.
- **Rastreabilidade.** O primeiro comparativo usou [20071b5d9](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/20071b5d9c0101ac3306ad978369e6bc812e9fe2). A única diferença para a revisão distribuída foi a [inclusão dos testes C27 no controle de cobertura do workflow](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/b0943a8edb836b53f328e9374063fb41e36d2734). A regressão, a atualização e a compilação executaram nessa última revisão.

### Como conferir

Na raiz do repositório, use Python 3.11 ou superior sem otimizações, Java e Android Build Tools 35.0.0. Ajuste os caminhos dos APKs. A opção `--c26` permite verificar também o arquivo de controle. No pacote de evidências, execute os mesmos comandos com `d=C27/validacao`.

```bash
d=docs/optimization/tcl-p755/C27/validacao
python3 "$d/lab/checar.py" "$d/data"
python3 "$d/lab/conferir-apk.py" "$ANDROID_HOME/build-tools/35.0.0" \
  NuvioTV-Plus-TCL-P755-Candidato-27.apk --c26 NuvioTV-Plus-TCL-P755-Candidato-26.apk
```

O primeiro comando reconstrói as tabelas a partir dos eventos e confere as comparações, inclusive os controles negativos. O segundo confere os arquivos contra os registros da [C27](C27/validacao/data/public-receipt.json) e da [C26](C27/validacao/data/control-receipt.json). Os scripts auxiliares `agrupar.py` e `extrair.py` documentam a extração dos artefatos originais de CI. Os dois comandos de conferência dispensam esses artefatos.
