# C37 para a TCL P755

Versão `1.2.0-beta.4-tcl-c37`, código `1122`, pacote `com.nuvioplus.tv.tclp755`. A prévia ARM32 usa a mesma assinatura da C36 e pode ser instalada por cima dela.

[Baixar APK](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-37/NuvioTV-Plus-TCL-P755-Candidato-37.apk) · [Revisão do APK](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/ceaf900788c90564e65680aa4271ff47bb003069) · [Verificações na TV](VALIDACAO-POS-C36.md)

## Antes de iniciar uma rodada

1. Abra **Configurações → Reprodução → Atalhos e diagnósticos locais → Limpar diagnósticos**. O foco inicial da confirmação fica em **Voltar**. Para apagar, selecione **Limpar diagnósticos** novamente.
2. Aguarde a mensagem de conclusão. Se a limpeza ficar incompleta, repita a operação no mesmo perfil antes de iniciar a reprodução. O aplicativo atualiza dois arquivos de preferências em etapas separadas.
3. Verifique o horário dos próximos registros. Os add-ons podem receber consultas em segundo plano logo após a limpeza. O teste precisa das opções de medição e coleta ativas.

O comando limpa incidentes, histórico de add-ons, logs avançados, tentativas recentes, sessões ao vivo atuais e antigas e o último diagnóstico de reprodução do perfil ativo. Invalida gravações pendentes da rodada anterior. Mantém consumo em bytes, progresso, biblioteca, atalhos, configurações, estado da coleta e outros perfis. Por isso, **Consumo de dados** ainda pode conter reproduções antigas.

## Controle remoto durante uma busca

O teste começa com seis fontes. O controle desce uma linha enquanto a busca continua. Um add-on que precede os demais responde com 140 itens. O teste envia dois comandos para cima, um para baixo e OK. Os índices do conjunto completo continuam ligados às URLs atuais.

| Comando após a resposta | Navegador da C36 | Navegador da C37 |
| --- | --- | --- |
| Primeiro toque para cima | Primeira fonte do lote inicial | Primeira fonte do lote inicial |
| Segundo toque para cima | Última fonte do lote novo | Barra de filtros |
| Para baixo e OK | Índice de origem 140 | Índice de origem 140 |

A [comparação local](C37/validacao/navegacao.json) isolou os arquivos `ManualSourceBrowser.kt` e `ManualCatalog.kt` da C36 e da C37 com o restante do ambiente em comum. O resultado se repetiu na seleção inicial, no player e no próximo episódio, nas APIs 35 e 36 com Robolectric em português. No Android TV do GitHub Actions, [os três testes da C37](../../../app/src/androidTest/java/com/nuvio/tv/ui/screens/player/SourceNavigationDuringSearchTest.kt) verificam também que a fonte permanece visível e em foco.

Antes de navegar, o aplicativo mantém a ordem habitual de instalação. Durante a navegação na busca, ele acrescenta os resultados tardios ao final e mantém os dados e a disponibilidade de cada opção atualizados. Uma nova consulta ou mudança de filtro recalcula a ordem. Os canais ao vivo também usam índices de origem com a ordem preservada. A comparação acima cobriu as três telas de seleção manual.

## Continuar assistindo

Com o Nuvio Sync, a C37 agenda a consulta de progresso e itens assistidos após 250 ms quando elegível. A C36 esperava 2,5 s no retorno ao aplicativo. O intervalo mínimo entre as consultas passou de 2 minutos para 10 s. Um retorno rápido do player pode deixar uma consulta agendada para o final desse intervalo. A página inicial em primeiro plano verifica atualizações a cada 60 s. Essa mudança pode aumentar o número de consultas.

Com dados em cache, o app pode atualizar o progresso assim que obtém as credenciais, em paralelo com a atualização dos add-ons. A primeira sincronização completa conserva a espera pelos add-ons. A biblioteca mantém o agendamento próprio. Trakt e Simkl continuam sujeitos à seleção do perfil.

Os testes com relógio virtual verificam agrupamento de pedidos, retorno rápido, troca de perfil, saída da conta e ausência de sobreposição durante uma resposta lenta. Os tempos acima são de agendamento. A latência da nuvem, o carregamento da arte e o tempo até a atualização do cartão na TCL física precisam ser medidos com a mesma conta nos dois aparelhos.

## Validação da atualização

[Compilação e testes JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51966778479) · [Android TV](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51966797051) · [Resultados](C37/validacao/results.json) · [Comparação por nome de teste](C37/validacao/cobertura.json)

| Variante | Aprovados na C36 | Aprovados novamente | Adicionais na execução da C37 | Total aprovado na C37 |
| --- | ---: | ---: | ---: | ---: |
| FullDebug | 4.212 | 4.212 | 9 | 4.221 |
| FullRelease | 821 | 821 | 23 | 844 |

O conjunto de Release inclui os nove novos testes e mais 14 testes existentes dos provedores de progresso. Há uma omissão em Debug, o teste de taxa de quadros com URL externa autenticada. Os nove casos da C36 para a abertura de episódios passaram nas duas variantes. Foram mantidas as regras de recuperação na mesma fonte, os controles de tráfego dos add-ons, o buffer, a memória nativa e o DNS.

Na execução local, o Gradle procurou um arquivo de assinatura ausente. O teste posterior usou uma chave temporária de desenvolvimento, removida após a compilação. As montagens de FullDebug e FullDebugAndroidTest para x86_64 e a tarefa de lint passaram. Os dois APKs locais apresentaram o mesmo certificado de teste. Oito verificações adicionais de interface em Robolectric passaram nas APIs 35 e 36, incluindo cancelamento, bloqueio do segundo clique durante a limpeza, mensagem de falha e nova tentativa com o armazenamento simulado.

### Android TV e primeira execução

O laboratório usou Android TV API 36, FullDebug x86_64 e mídia sintética. As 17 tarefas passaram depois da repetição de duas delas, com o mesmo commit, os mesmos critérios e os mesmos prazos. A suíte principal passou em 87 verificações e as tarefas de painel e controle em mais oito. As migrações verificaram separadamente as seis combinações das três políticas HTTP e dois estados de medição. Cada combinação percorreu instalação da C36, atualização para a C37, reabertura e reinício. Foram conferidos o consumo já acumulado, a continuidade do progresso, os favoritos, os registros recentes, os ajustes de reprodução, os controles, a política de HTTP, o DNS e o isolamento de três perfis.

* Na [primeira execução de ASK com medição ativa](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51966797051/job/160672628571), as três primeiras etapas passaram. Depois do reinício do emulador o executor informou `Process crashed` antes de anunciar o teste. O arquivo de pilha estava vazio. Não foi possível determinar a causa. A [repetição](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51966797051/job/160750846934) passou nas quatro etapas.
* No [controle da C36](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51966797051/job/160672628589), a primeira execução de `ab-delayed-trim-paced` encerrou a janela de observação sem executar a troca. O comando constou como `did=false` e o último progresso conjunto ocorreu em 5.887 ms. A [repetição](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51966797051/job/160750846959) passou. A C37 já havia passado na primeira tentativa.

### Trocas de fonte

Em 36 pares com a ordem das versões alternada, a mediana das diferenças de tempo entre comando e progresso conjunto de áudio e vídeo foi **+4 ms** na C37. A mediana dos valores absolutos das diferenças foi 148,5 ms. A C37 demorou mais em 19 pares. As medianas por versão foram 1.337 ms na C36 e 1.369 ms na C37. A diferença entre as duas medianas e a mediana das diferenças pareadas medem coisas distintas. Esses ensaios não demonstram uma mudança sistemática de velocidade na TV.

Nos 24 casos com trecho compartilhado ou atraso manual, a C37 confirmou a continuidade e o marcador visual ficou a menos de 1 s da posição anterior. Nos 12 casos sem trecho comum, a retomada de áudio e vídeo não garante a mesma cena. O recuo mediano do marcador nesses casos sintéticos foi de 41,938 s na C36 e 41,971 s na C37. Essa limitação anterior permanece.

A conferência estrita das contagens antes e depois da liberação do player detectou uma diferença em um ensaio da C36. O relatório inicial leu 20 pedidos aos 27.577 ms. O servidor registrou o 21º aos 27.580 ms, antes do evento de remoção aos 27.715 ms. A leitura final e o registro do servidor concordaram em 21. Houve um evento de erro de transporte após a remoção, sem nova tentativa. O par foi mantido. A [conferência dos 72 ensaios](C37/validacao/limite-coleta.json) verificou a ordem desses eventos e não detectou outra diferença.

[Tempos por etapa](C37/validacao/etapas.json) · [Pares](C37/validacao/pares.json) · [Continuidade](C37/validacao/continuidade.json) · [Recuperação](C37/validacao/recuperacao.json) · [Contraprova](C37/validacao/contraprova.json)

## Distribuição e reprodução das verificações

[Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51995575216) · [Anexo do APK](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51995725465) · [Publicação](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-37) · [Recibo](C37/validacao/recibo.json) · [Identificadores e hashes dos artefatos](C37/validacao/artefatos.tsv)

A tag `tcl-p755-candidato-37` identifica o código compilado. A documentação ficou em um commit posterior na mesma branch. O ambiente protegido usou `tcl-signing-v3`. A comparação entre o APK antes e depois da assinatura encontrou 1.100 entradas de conteúdo idênticas. O pacote manteve o certificado, as assinaturas v2 e v3 e as 28 bibliotecas ARM32 da C36. O arquivo baixado da publicação coincidiu byte a byte com o arquivo assinado pelo Actions.

| Arquivo | SHA-256 |
| --- | --- |
| Sem assinatura | `8ec807e1c9b503de8c7a826ffcaa3695cd1666963ad2c898fcc1799b2226f194` |
| Assinado e publicado | `3ee1fac00a16e278c4b2edbf0748227c74d6bec669037a7a08c625c582a97d46` |

Para verificar o arquivo publicado, use Python 3.11 ou posterior e os Android Build Tools 35.0.0. A partir da raiz do repositório, indique os caminhos locais para os APKs oficiais das duas versões.

```bash
v=docs/optimization/tcl-p755/C37/validacao
python3 "$v/conferir.py" "$ANDROID_HOME/build-tools/35.0.0" "$APK_C36" "$APK_C37" --receipt "$v/recibo.json"
```

Enquanto os artefatos do GitHub estiverem disponíveis, extraia os XMLs de `tcl-jvm-tests` em `artefatos/jvm`. Coloque cada artefato final do laboratório em `artefatos/migrations/<nome-do-artefato>`. A tabela também inclui os dois artefatos da tentativa inicial. Guarde-os em separado. Use os identificadores mais recentes de cada nome para os testes finais.

```bash
python3 "$v/conferir-testes.py" artefatos
python3 "$v/limite-coleta.py" artefatos/migrations
mkdir -p comparacao
python3 "$v/pares.py" artefatos/migrations comparacao --describe
python3 "$v/etapas.py" comparacao/trocas.csv
```
