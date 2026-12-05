# Correções comuns para o TCL C08

A série parte do TCL C07 compilado em `6712857c614ee663afadf2bfafec404d75e3a766` e do seu registro documental em `2734febffdfc3a8a33f804cedbaa55617b9231ec`. Os commits abaixo foram preparados para a Multilaser e podem ser selecionados na ordem da tabela. [Base C07](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/6712857c614ee663afadf2bfafec404d75e3a766)

| Commit | Mudança | Contrato a validar novamente |
| --- | --- | --- |
| [c314c72](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/c314c726e01279c347f71b236cc02fbb26a80bc3) | Relógio do DNS e fixtures de prazo | CloudflareDns, AppDns.Session e testes de DNS |
| [467d830](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/467d8306a12fb51905e9deb6cfc64042639a0d29) | Preâmbulos DASH no limite do detector | ManifestPrefix, Media3 1.8.0 e instrumentação DASH |
| [cac275f](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/cac275f687293891c8765dbd5738e675d04727b4) | Classificação de memória | MemoryBudget, cache, interface e limites de chunks |
| [1892701](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/1892701abf2b8e1008be5b6f0741dbbf0b78d01d) | Requisição de Continuar assistindo | Coil 3.3.0, fallback e chaves do cache |
| [a6ddef0](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/a6ddef0127a47b9de8abd99a2caed4de9064139d) | Intenção de reprodução e seeks | Teclas, recuperação, sala e callbacks do player |
| [884d0e1](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/884d0e1ffa55ba376b53d0d984b5d06590ca257a) | Registro histórico da A08 | Documentação TLS e contratos do C07 |
| [644635a](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/644635a4043003c5d357eb1dfc56750f77434153) | Fixture de pausa em buffering | Aplica-se após o commit de intenção de reprodução |
| [12a370a](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/12a370ad834884d302d8b452949ad1282c30231a) | Encerramento da fixture de disponibilidade | Aguarda as corrotinas da fixture antes de restaurar o dispatcher Main |
| [c77888f](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/c77888f1fe6ec2bf40882afb5294aa7d3f7d39c7) | Identidade da requisição Coil com blur | Aplica-se após o commit de Continuar assistindo. Lê a chave completa da requisição testada no Android. |

A ordem reproduz o histórico da Multilaser. Os quatro primeiros commits tratam áreas separadas. O commit de reprodução agrupa o handler, as teclas, a intenção de recuperação e a retirada da configuração inoperante do scrubbing. O registro A08 aponta para o relatório presente na base documental. Se a TCL avançar enquanto isso, resolva as diferenças sobre a revisão que for escolhida para o C08.

A correção da fixture faz parte do recorte compartilhável. A identidade, os recursos de launcher, o painel da Multilaser, o gate de assinatura e o fluxo de publicação pertencem ao candidato TL042.

## Situação do TCL C08 no encerramento

A branch TCL avançou separadamente para `2896ea90204341470549852f869a733625841833`. O commit `2ab3c6bd40ae9d8294f3e75f69cc3d185931a65b` já usa `elapsedRealtime()` e reconhece instruções de processamento e DOCTYPE local simples no DASH. Para o DNS, compare as fixtures e reaproveite apenas a cobertura que faltar. Para o DASH, avalie separadamente as variantes aceitas pela instrumentação Android da Multilaser com aspas e subconjunto interno. [Correções que já chegaram ao TCL](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/2ab3c6bd40ae9d8294f3e75f69cc3d185931a65b)

A pausa, o scrubbing, o prefetch e a classificação de memória seguem como candidatos ao aproveitamento. Compare os hunks de reprodução com os filtros, o estado de busca e a recuperação HTTP 404 já adicionados ao C08. A lista acima registra a origem das correções e a ordem usada na Multilaser. [Estado do TCL C08](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/2896ea90204341470549852f869a733625841833)

## Validação no C08

- Repita a contraprova DNS pelo relógio Android controlado, a suíte de cache, prazos e geração de rede e a comparação do APK produzido.
- Repita DASH, HLS, AES, redirect e TLS com as dependências resolvidas do C08. Rode as fixtures Android de DASH e Coil para exercitar o parser e o cache reais.
- Repita pausa em buffering, LiveWindowPlaybackRecovery, preview/commit pelo controle e perda de interação. Teste busca, sala, add-ons, histórico e player externo.
- Repita a classificação de memória com heap de 256, 512 e 1024 MiB e sinal low-RAM verdadeiro, falso ou indisponível.

## Ideias ainda condicionadas à evidência

- Agrupar seeks depende de medir comandos distintos, tecla segurada e mudança de direção, com pausa preservada.
- Pré-carregar mídia do próximo episódio depende de demonstrar o gargalo e medir rede e memória com a sessão atual em execução. A pré-busca opcional de fontes do C07 já cobre outro estágio.
- Coordenar retries exige contar pedidos, prazos e cancelamento num servidor controlado. O código já tem limites distintos por camada.
- Atribuir uma falha ao DNS depende dos eventos da rota relevante. Um teste genérico de DNS tem escopo próprio.
- Troca automática de decoder, presets de buffer, offsets de áudio e reescrita de timestamps exigem falha reproduzível e comparação no cenário afetado.
