# NuvioTV Plus para TCL P755 · C38

[Baixar o APK ARM32](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-38/NuvioTV-Plus-TCL-P755-Candidato-38.apk) · [Publicação](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-38) · [Código do aplicativo](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/205a830a2f65d0028758b182fef3280198244458)

Versão `1.2.0-beta.4-tcl-c38`, código 1123. A C38 mantém o pacote `com.nuvioplus.tv.tclp755` e o certificado da C37. A instalação pode ser feita sobre a anterior. A validação foi em laboratório. Ainda falta o teste físico na P755.

## O que observar na TV

1. Limpe os diagnósticos do perfil e anote a fonte de um canal ao vivo. Deixe tocar por um minuto.
2. Troque de A para B. Se a mensagem indicar risco de mudança de cena, abra **Fontes**. A opção **Voltar à fonte anterior** exige confirmação e só aparece se a lista atual ainda contiver uma única correspondência da fonte de origem para o mesmo canal e perfil. O botão volta à fonte. A transmissão pode já ter avançado.
3. Teste também de B para A e com um atraso intencional. Registre separadamente segundos de espera, segundos de cena repetida ou perdida e o último trecho reconhecível. Guarde a sessão e a decisão HLS em cada sentido.
4. Se a transmissão falhar sozinha, registre o horário e a fonte antes e depois. A recuperação ainda prioriza a própria fonte. O aviso de troca manual não aciona outra troca automática.

## Como a C38 avalia a continuidade

`HlsLiveOverlap` observa as leituras normais de segmentos MPEG-TS sem criptografia. Guarda até 24 resumos de segmentos concluídos, cada segmento de origem com no máximo 2 MiB. Pode reconhecer uma nova divisão quando o destino contém um agrupamento único dos mesmos bytes, com contexto anterior e posterior à cena. Não faz requisições adicionais para procurar a cena. O modo passivo dispensa espera pela prova. Aceita a prova apenas se o manifesto aplicado ainda corresponder. Mudanças de codificação, criptografia, cortes incompletos ou ambiguidade podem impedir a identificação.

`HlsSourceHandoff` usa a mesma margem para uma cena identificada no carregamento e quando a mídia fica pronta. Exige pelo menos duas durações-alvo do destino mais 1,5 s de conteúdo publicado a partir do ponto proposto. É uma margem na playlist, diferente do buffer baixado. Se faltar o manifesto em uma troca ao vivo dinâmica, a posição herdada é descartada. Comandos explícitos posteriores e mídia finita seguem o fluxo anterior. O registro inclui janela e duração-alvo de origem e destino, modo, etapa, motivo e, quando disponível, margem selecionada. Esses campos não incluem endereços das fontes.

Mantivemos os ajustes de buffer, memória nativa e rede, o DNS, as proteções de requisições, as regras de episódios e os recursos da C37 de navegação durante a busca, limpeza dos diagnósticos e sincronização. Não houve alteração de valores do perfil na atualização.

## Resultados de cena e tempo

Os [94 registros de troca](C38/validacao/cenas.csv) incluem 36 pares C37/C38, em ordens alternadas ACCA e CAAC, além de percursos auxiliares. O tempo de retomada vai do comando ao avanço conjunto de áudio e vídeo. O deslocamento compara o primeiro marcador sintético amostrado após esse avanço ao ponto do programa no comando. Valores negativos indicam repetição, positivos indicam avanço. A amostragem e o próprio tempo de retomada afetam a medida.

| Condição | Trocas C38 com prova de cena | Mediana do deslocamento C38 | Retomada C37 | Retomada C38 | Mediana das diferenças pareadas |
| --- | ---: | ---: | ---: | ---: | ---: |
| Atraso intencional | 12/12 | +0,510 s | 1.720 ms | 1.781,5 ms | −44 ms |
| Trecho comum | 12/12 | +0,384 s | 1.479 ms | 1.746,5 ms | +128,5 ms |
| Sem equivalência utilizável | 0/12 | −42,011 s | 1.412,5 ms | 1.475 ms | +83 ms |

A C38 demorou mais em 21 dos 36 pares. A mediana das diferenças foi de +73,5 ms. No trecho comum o sentido da diferença mudou com a ordem dos ensaios. Os dados não sustentam uma promessa de ganho de velocidade. Nos 72 ensaios pareados, as contagens de segmentos no resumo e na liberação coincidiram.

**O recuo de aproximadamente 42 s persiste na janela curta.** O valor mediano da C37 foi de −42,101 s. Na C38, a cena correspondente deixaria apenas 2,32 a 3,10 s publicados, abaixo dos 31,5 s necessários nesse destino. O ponto padrão deixa 45,045 s. Copiar a posição numérica da origem produziria um recuo teórico de 96,096 s. Na volta isolada B → A o marcador avançou 36,230 s. Na segunda troca do percurso A → B → A avançou 44,016 s. São observações individuais no gerador, sem previsão para um canal real.

Os cinco testes JVM da C38 incluem um controle com as 12 posições registradas na investigação da C37, agrupamentos sintéticos e margem suficiente. Todos os 12 agrupamentos completos foram identificados. Alteração de bytes, leitura parcial, cancelamento, manifesto desatualizado e observação desativada impediram a confirmação. Esse controle verifica a regra de decisão. A transmissão sem referência utilizável continua sujeita a saltos.

[Tempos pareados](C38/validacao/pares.json) · [Continuidade](C38/validacao/continuidade.json) · [Qualidade](C38/validacao/qualidade.json) · [Recuperação](C38/validacao/recuperacao.json) · [Percursos longos](C38/validacao/prolongado.json)

## Reinício do Android TV

A [primeira execução](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52010807261/attempts/1) passou em quatro das seis migrações. Em ambas as combinações de DNS com a política HTTP BLOCK, a instalação, a atualização e a reabertura passaram. Após reiniciar, o Android já confirmava novo boot, usuário desbloqueado, pacotes e executor. Mesmo assim, o processo demorou cerca de 19,6 s para chegar a ATTACH. Houve um evento de aplicativo sem resposta (ANR) nos dois processos, após LISTENER e antes dos marcos APP e TEST. Para DNS desativado o Android registrou saída por ANR. Com DNS ativado registrou CRASH_NATIVE após o ANR. Os marcos são do APK de depuração. Não há pilha nativa conclusiva ou evidência que atribua os encerramentos ao DNS, ao player ou à TV física.

[Dados filtrados da primeira rodada](C38/validacao/primeira-rodada.json) · [Repetição](C38/validacao/reinicio.json) · [Ensaio adicional](C38/validacao/reinicio-fila.json)

A [repetição dos dois trabalhos](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52010807261/attempts/2) passou com o mesmo código. A matriz terminou em 17/17. O [ajuste do laboratório](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/6cdcd2a5188aeb34283245cb11161c04c2559bb3) alterou somente os dois scripts Python de reinício e testes. Ele aguarda a confirmação do Android de que as filas de broadcasts esvaziaram antes de repetir as verificações do usuário e do executor. A espera é exclusiva do emulador. O registro distingue as saídas declaradas pelo Android, incluindo memória, ANR e falha nativa. Atribui a causa apenas com boot, pacote, intervalo e PID coerentes e um único motivo aplicável.

No [ensaio com a fila](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52013814902) passaram as seis combinações de política HTTP e DNS. A espera pela fila variou de 9.295 a 18.773 ms. Nos seis casos existiu uma abertura anterior do pacote em outro processo. A validação separou o processo anterior dos marcos do teste. Os dados sustentam manter a verificação e a coleta. Como as repetições também passaram no ensaio original, ainda não é possível concluir que a nova espera elimine o encerramento.

## Verificações

O [build](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52010788604) aprovou 4.226 testes FullDebug e 849 FullRelease. A [comparação por classe e método](C38/validacao/cobertura.json) confirma os 4.221 e 844 aprovados da C37, mais cinco em cada conjunto. Os conjuntos se sobrepõem. O teste FullDebug de taxa de quadros com URL de mídia externa permaneceu ignorado. [Resultados completos](C38/validacao/results.json).

O emulador Android TV API 36 x86_64 aprovou 96 testes instrumentados, incluindo a seleção explícita do retorno pelo controle. O ensaio local de interface com Robolectric em API 35 e 36 aprovou oito execuções de navegação e retorno. As seis verificações Python locais incluíram fila de broadcasts, prontidão do usuário, motivos de saída e descarte de casos ambíguos. A execução de migração verificou três perfis com seis combinações de política HTTP e DNS durante a instalação da C37, atualização, reabertura e reinício. A assinatura e o conteúdo do APK ARM32 foram verificados separadamente.

## Distribuição e auditoria

O GitHub Actions executou a [assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52017463923) e [anexou o APK](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52017650547). A tag `tcl-p755-candidato-38` aponta para o commit do APK. O ajuste do laboratório e esta documentação ficam em commits posteriores na mesma branch. Conferimos as assinaturas v2 e v3, as 1.100 entradas de conteúdo comparadas antes e depois da assinatura e a igualdade das 28 bibliotecas nativas ARM32 em relação à C37.

[Recibo](C38/validacao/recibo.json) · [Conferência do download](C38/validacao/publicacao.json)

SHA-256 do APK publicado `2bc9ba45808bc91dc29829d323acdeefc66eec904c436072bd974d4911dbbfa6`

Para reproduzir, use Python 3.11 ou posterior, JDK 17 e Android Build Tools 35.0.0. Coloque os XMLs de `tcl-jvm-tests` em `artefatos/jvm`. Extraia os artefatos do laboratório em subpastas com seus nomes originais em `artefatos/migrations`, usando o último arquivo de cada trabalho. Mantenha os seis artefatos do ensaio adicional em `artefatos/fila`. Os arquivos da primeira rodada com falha estão identificados por ID e resumo SHA-256, sujeitos à retenção do GitHub.

```bash
v=docs/optimization/tcl-p755/C38/validacao
python3 "$v/conferir.py" "$ANDROID_HOME/build-tools/35.0.0" C37.apk C38.apk --unsigned tcl-full-release-unsigned.apk --receipt "$v/recibo.json"
python3 "$v/conferir-testes.py" artefatos
python3 "$v/reinicio.py" artefatos/migrations
python3 "$v/reinicio.py" artefatos/fila --fila
python3 "$v/limite-coleta.py" artefatos/migrations
mkdir -p comparacao
python3 "$v/pares.py" artefatos/migrations comparacao --describe
python3 "$v/etapas.py" comparacao/trocas.csv
python3 "$v/cenas.py" artefatos/migrations
python3 -B scripts/c17/test_restart.py
```
