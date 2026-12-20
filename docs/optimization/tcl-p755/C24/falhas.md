# Histórico de testes e limites de contagem

Os [XML tabulados](jvm.csv) têm dois escopos. Nas etapas dirigidas locais, os XML preservados contêm somente as novas classes C24. O Gradle também executou testes históricos em algumas etapas. O número da execução completa é distinto do subconjunto de novas classes. As etapas base, full, complete, clean-suite e uncached usam a suíte completa da variante indicada. O build do Actions roda FullDebug e o subconjunto explícito de FullRelease. A descoberta de classes e métodos C24 é obrigatória nas duas saídas de CI. Ver [casos compactados](jvm-casos.csv.gz). Um método com várias trajetórias conta uma vez.

| Etapa | Evidência e desfecho |
|---|---|
| base | 4.030 casos por variante na C23, sem falhas. |
| red | 4 falhas em 5 métodos novos na produção intacta. O controle saudável passou. |
| reading | 4 falhas em 6 métodos novos. A observação sozinha não resolveu o problema. |
| vod | 2 falhas em 20. Permanecia a espera offline. Um mock relaxado de PlaybackSourceRenewalControllerTest devolvia um erro fatal sintético no cenário sem erro. O teste passou a informar ausência de erro de forma explícita, sem retirar as asserções. O fatal tem caso adverso próprio. |
| vod2 | 1 em 27, o aviso de rede ainda ausente. No subconjunto C24, 1 em 13. |
| net-only e isolated | A montagem isolada da mudança de rede teve importação duplicada de PlayerScreen, corrigida na cópia. Na repetição, 3 falhas de VOD em 21 testes, 3 em 9 na parte C24. A espera offline passou. |
| network | Compilação da instrumentação interrompida pelo acesso a requestedPermissionsFlags anulável. Os XML anteriores não contam como outra rodada. |
| network2 e terminal | Nenhuma falha em 33 e 36 testes dirigidos, respectivamente. Na parte C24 são 17 e 20. |
| full | Uma falha FullDebug em PlayerPlaybackCommandTest. Ao rearmar o monitor, o estado de modo HTTP do mock relaxado era um Object genérico. O teste passou a fornecer BLOCK tipado em 3e5788fae. Teste isolado repetido com sucesso. |
| complete | Uma falha FullDebug em HomeEnrichmentRepositoryBoundaryTest. A segunda requisição esperada pelo teste de transporte não apareceu. O método passou em quatro repetições na C23 e quatro na C24 na ordem A C C A A C C A. Sem alteração do repositório Home. A causa da intermitência permanece aberta. |
| clean-suite e uncached | 4.050 por variante na C24, sem falhas. A execução FullRelease sem reutilizar o resultado também passou. |

Nas suítes locais completas há uma única exclusão histórica por variante. FrameRateUtilsAfrTest requer um link de debrid privado para mídia real sem extensão. Não houve credencial nem URL pessoal injetada. Os resultados não representam cobertura física de troca automática de frequência.

## Android TV e Actions

Cada execução, SHA completo, job e repetição estão em [jobs.csv](jobs.csv). Os [artefatos](artefatos.csv) têm o digest do ZIP informado pelo GitHub e conferido localmente. [android.csv](android.csv) contém os XML da instrumentação baseada no Gradle. [duracao.csv](duracao.csv) é o recibo independente das sessões por am instrument, cujo shell exige também OK (1 test) e os hashes de instalação. O nome de uma pasta ou a conclusão verde de um teste de observação não prova que houve imagem, som ou êxito do cenário injetado.

- [Calibração](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50621920528) executou 1108 nas duas preferências. As letras C e D dessa calibração têm significado local. Conferir sempre o código em [instalações](instalacoes.csv).
- [Migração inicial](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50622631466) teve seis falhas de compilação e [supervisão inicial](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50623132966) teve duas com a mesma causa. C20UpgradeFixture acessava flags anuláveis sem verificar. A correção 8c0f96f9e exige a presença do vetor. Nenhuma dessas oito falhas corresponde a instalação bem-sucedida.
- [Repetição](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50623283669) em 97b30562d com os oito trabalhos e a preparação passou. A nova variante de estímulo com pacotes nulos foi incluída depois.
- A [primeira integrada](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50623651734) em d213b65d0 foi cancelada na preparação da mídia para ser substituída pela revisão contendo a correção do mock. Não se atribuem observações dela à versão compilada.
- Na [integrada da produção](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50624346540), as medições curtas check validam preparação. As linhas full compõem a comparação principal. Os trabalhos históricos exercitam revisões antigas em separado.

- Na [primeira compilação do Actions](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50625976221/job/156213881175), FullDebug descobriu 4.050 testes, com uma exclusão e uma falha. AddonManagerViewModelReorderTest recebeu UncaughtExceptionsBeforeTest em TestScopeImpl.enter antes de executar o corpo do caso de ordem pendente. O log não identifica a origem da exceção de corrotina anterior. Não atribuir a causa ao add-on ou ao player. O pacote de add-ons não tem diff de produção. [Quatro repetições](addon.csv) do grupo, em AC e CA, descobriram e passaram 13 casos cada. O reenvio da mesma revisão do workflow passou na etapa de testes sem modificar filtros. O resultado inicial permanece em jobs.csv como build-first.

## O que ainda não foi demonstrado

- A comparação com o oficial executou componentes isolados e inspecionou pacotes. Faltam testes completos em tempo real com dois aplicativos, mesma fonte autorizada e mesmo aparelho físico. Não há prova da origem de um 404 do BestCine.
- Offline, perda de validação, respostas obsoletas, reserva esgotada sem callback e comandos em fronteiras de suspensão têm testes de política e controlador. Não foi demonstrada cada intercalação possível numa TV real, nem uma interrupção do acesso residencial. A grade DNS usa resposta controlada.
- O vídeo do emulador tem evidência amostrada em ensaios específicos. As amostras não equivalem à captura de todos os quadros. O áudio foi verificado por padrões da entrada e avanço interno. Não há microfone, captura digital de saída ou prova de sincronismo perceptual.
- A medição de desligamento cobre chamadas de parada, descarte de trabalhos e liberação exercitada pelos testes. Não há inventário de todos os buffers de hardware ou de todos os listeners do sistema em dispositivo físico.
- O comportamento anômalo do filme original continua sem causa isolada. O contrapeso de 18 minutos não equivale a um segundo filme integral. Manter a restrição a pré-release de teste. Uma falha reproduzível de continuidade no aparelho deve impedir a promoção para estável.
