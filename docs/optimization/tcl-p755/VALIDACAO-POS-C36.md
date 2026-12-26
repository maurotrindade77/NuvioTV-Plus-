# Validação após a C36 na TCL P755

Base de trabalho `5ef124cbeb30` da branch `nuviotv-tv-p755`. A tag `tcl-p755-candidato-36` continua apontando para a versão que está em teste na TV.

## Navegação enquanto a busca está aberta

Ao chegar uma resposta de um add-on instalado antes dos demais, a ordenação normal podia inserir muitas linhas acima do cartão em foco. A identidade da fonte continuava correta, mas o controle passava a navegar no meio da lista.

Antes do primeiro comando, a lista continua seguindo a ordem de instalação e abre no topo. Ao navegar pelas linhas durante uma busca, a tela guarda a ordem das identidades já exibidas. As novas fontes aparecem depois delas. Cada resposta atualiza os dados, a elegibilidade e o índice de reprodução. Uma linha removida sai da lista. Ao mudar de filtro ou iniciar uma nova busca, a tela volta a calcular a ordem.

**Como conferir na TV.** Abra a lista de um título com várias origens. Enquanto alguma estiver procurando, desça até a segunda fonte. Aguarde o fim da busca. Um toque para cima deve alcançar a primeira fonte e o seguinte deve alcançar os filtros. Verifique também o OK, a lista dentro do player, a troca de episódio e os canais ao vivo. Repita sem usar o controle durante a busca para conferir a ordenação original.

## Limpeza antes de uma nova rodada

Em **Configurações → Reprodução → Atalhos e diagnósticos locais → Limpar diagnósticos**, confira a confirmação. O foco inicial fica em **Voltar**. Após confirmar, aguarde a mensagem de conclusão antes de iniciar o teste.

A limpeza retira os incidentes, as respostas de add-ons, os logs avançados, as tentativas recentes em memória, os registros ao vivo atuais e legados e o último diagnóstico de reprodução. O aplicativo verifica o perfil e o vínculo da conta. Escritas pendentes da sessão antiga são invalidadas. Os dois arquivos de preferências têm transações separadas. Se uma etapa falhar, a mensagem pede uma nova tentativa.

A medição de consumo e o histórico de bytes continuam disponíveis em **Consumo de dados**. O progresso, a biblioteca, os ajustes de reprodução, a opção de coleta e os demais perfis são preservados. A coleta de novos diagnósticos depende das opções que já estavam ativas.

**Como conferir na TV.** Primeiro cancele a confirmação e verifique os registros anteriores. Depois confirme a limpeza, confira os contadores e faça uma reprodução curta. Verifique se os novos registros têm o horário da rodada. Consultas de add-ons em segundo plano iniciadas após a limpeza podem gerar novos registros.

## Continuar assistindo

Na [referência pública do NuvioTV](https://github.com/NuvioMedia/NuvioTV/blob/6e98d46d8eb6b6ab3b857574a066866f67b7d6d4/app/src/main/java/com/nuvio/tv/core/sync/StartupSyncService.kt), o retorno ao aplicativo também tinha espera de 2,5 segundos e intervalo mínimo de dois minutos. Esses valores, isoladamente, não explicam a diferença percebida. A [tela inicial de referência](https://github.com/NuvioMedia/NuvioTV/blob/6e98d46d8eb6b6ab3b857574a066866f67b7d6d4/app/src/main/java/com/nuvio/tv/ui/screens/home/HomeViewModelContinueWatching.kt) já podia exibir o primeiro resultado sem esperar mais 500 ms. A revisão pública consultada pode diferir do APK oficial usado na comparação.

* O app solicita apenas as alterações do progresso e dos itens assistidos após 250 ms quando a consulta é elegível. Reúne eventos próximos, evita sobrepor essas consultas e respeita um intervalo mínimo de 10 s. No retorno rápido do player ou à tela inicial, uma solicitação dentro desse intervalo aguarda o fim da espera.
* Enquanto a página inicial está em primeiro plano, há uma verificação a cada 60 s. Sair da tela interrompe esse temporizador. O custo é um aumento possível das consultas de progresso. A biblioteca e os catálogos mantêm seus intervalos independentes.
* Com dados locais já disponíveis, o app pode buscar progresso após obter as credenciais, enquanto os add-ons atualizam. A primeira sincronização completa mantém a dependência dos add-ons. Trakt e Simkl continuam seguindo as preferências do perfil.
* O primeiro resultado pode aparecer assim que o provedor é identificado. A espera extra por essa identificação tem limite de 500 ms. O app continua agrupando alterações sucessivas e evita trocar os cartões durante a reprodução. Uma leitura antiga do disco não deve substituir os dados novos ou aparecer em outro perfil.

**Como medir na TV.** Com a mesma conta e perfil, avance um episódio em outro dispositivo e confirme que o servidor recebeu o progresso. Compare o tempo até o cartão correto aparecer após retornar ao aplicativo, voltar do player e manter a Home aberta. Repita com uma troca de perfil. Registre separadamente o provedor, o tempo até atualizar a posição e o tempo até carregar a arte. Os intervalos acima controlam o agendamento e não garantem um tempo de resposta da nuvem.

## Verificações locais

* A tarefa `:app:testFullDebugUnitTest` passou em 580 suítes. Dos 4.222 testes, 4.221 passaram e o projeto ignorou o teste de taxa de quadros que exige credenciais externas. A primeira execução encontrou duas falhas no caminho de troca de provedor. A correção informa o perfil de origem nas gravações do cache. A segunda execução completa incluiu os dois casos e passou sem falhas.
* Os testes de navegação inseriram um lote de 140 fontes antes das já exibidas e conferiram a posição visual, a volta aos filtros e o índice efetivo do OK. Em uma execução local com Robolectric, os três cenários de `SourceNavigationDuringSearchTest` passaram tanto na API 35 quanto na 36. Um teste separado na API 36, com dados simulados em português, conferiu o foco em **Voltar**, o cancelamento e a confirmação única da limpeza.
* Os testes de armazenamento utilizaram diretórios temporários e dois perfis. Os testes do agendador usaram relógio virtual para verificar o intervalo mínimo, o retorno rápido, a troca de conta e a ausência de consultas simultâneas durante uma resposta lenta.
* O emulador do SDK permaneceu sem autorização do ADB. As verificações de interface usaram Robolectric em uma configuração local separada. O comportamento no controle físico e a latência entre dispositivos com uma conta real ainda precisam de medição na TCL.
* A montagem local de `FullDebug` para x86_64 e de `FullDebugAndroidTest` passou, incluindo `lintVitalFullDebug`. O `apksigner` confirmou a assinatura v2 dos dois arquivos com o mesmo certificado de desenvolvimento. Esses pacotes são de teste. A numeração, a assinatura de distribuição e a publicação da C36 permanecem inalteradas.
