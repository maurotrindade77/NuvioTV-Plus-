# C12 · roteiro de teste na TCL P755 e na Multilaser

Use o mesmo FullRelease `1.2.0-beta.4-tcl-c12` (`1097`) nas duas TVs. Comece com o buffer padrão em cada aparelho. Mantenha o DNS e a política de HTTPS → HTTP que já usa. Desative **Memória nativa do ExoPlayer** e **Cache de vídeo (VOD) em disco** para o teste de campo.

| Cenário | TCL P755 | Multilaser |
| --- | --- | --- |
| Fontes | Confira a lista inicial, **Trocar fontes** e **Opções de Fontes** de outro episódio. Faça uma combinação de idioma e resolução em um episódio real. Mova o foco para um cartão diferente do cartão **Assistindo**. | Repita os três caminhos. Observe legibilidade, tamanho dos cartões e navegação com o controle. |
| ESPN ao vivo | Teste BestCine VIP e FênixTV VIP. Registre o tempo observado por fonte. | Teste BestCine VIP e FênixTV VIP. Registre o tempo observado por fonte. |
| SporTV ao vivo | Priorize BestCine VIP. Quando possível, ultrapasse 30 minutos e anote tela cinza, erro ou reconexão. | Observe BestCine VIP e FênixTV VIP e registre as durações separadamente. |
| Telecine Pipoca ao vivo | Use BestCine VIP. Quando possível, compare com a sessão anterior de 2 h 11 min. | Use BestCine VIP e registre a duração e os eventos deste aparelho. |

Em cada sessão, anote aparelho, versão, add-on, canal, fonte ou qualidade quando identificável, rede e modo de buffer. Ao comparar os modos, mantenha a mesma TV, add-on e fonte sempre que possível, anote o que mudou e abra uma nova sessão.

Na rodada experimental com buffer personalizado, use mínimo de 15 s, máximo de 45 s, inicial de 5 s, após travamento de 3 s e histórico de 0 s. Ligue **Gerenciamento de uso de memória**. Mantenha **Rede personalizada**, **Conexões paralelas**, **Memória nativa do ExoPlayer** e **Cache de vídeo (VOD) em disco** desligados. Se puder medir memória do processo e buffer à frente, compare sob as mesmas condições e identifique o modo.

Para cada incidente, registre o momento e a duração, presença do ícone de carregamento, imagem, som e se o contador avançava. Trate uma pausa com carregamento e uma tela cinza sem som como ocorrências distintas. Se a tela cinza voltar, abra **Trocar fontes**, confirme uma fonte com **OK** e anote se imagem e som retornam. Registre a recuperação ao voltar à coleção separadamente, caso seja necessária. **Recarregar** atualiza a lista de fontes.

Depois de sair, abra **Configurações → Reprodução → Diagnóstico da reprodução ao vivo**. O diagnóstico guarda a última sessão local do ExoPlayer, com tempo em milissegundos e identificação de cada tentativa. As páginas mais recentes aparecem primeiro. Guarde uma captura das páginas relevantes antes de iniciar outra sessão. Os eventos `rebuffer-start` e `rebuffer-end` mostram a pausa detectada pelo player e sua duração. Os contadores de vídeo e o sinal do relógio de áudio ajudam na investigação. A confirmação de imagem e som vem da observação da TV.
