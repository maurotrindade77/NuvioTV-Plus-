# NuvioTV Plus para TCL P755 · C49

[APK assinado](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-49/NuvioTV-Plus-TCL-P755-Candidato-49.apk) · [Publicação](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-49) · [Código compilado](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/5b394749bfd22681cfc079f74cd49ebfe0f13ee6)

Versão `1.2.0-beta.4-tcl-c49`, código 1134, pacote `com.nuvioplus.tv.tclp755`, ARM de 32 bits. A referência de instalação e comparação é a [C48 publicada](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/029d552e1527ee45c21ef7c1c02eebb83de181fd), de código 1133. O commit da documentação é posterior ao binário.

**Instalação** — Na TCL P755, instale sobre a C48 preservando os dados. A correção de canais antigos é opcional e deve ser confirmada no perfil correspondente. Para testar o acesso pela agenda em mais de uma origem, use as instruções de Esportes do dia abaixo.

## O que muda na TV

### Abertura do canal e fontes

No caminho comum de Catálogo, Favoritos, Recentes, Busca e dos canais salvos, a C48 podia aguardar a ficha completa e o enriquecimento de dados antes de liberar a reprodução. A presença da tela escura no teste da ESPN é compatível com esse caminho. Não há cronômetro ou registro suficiente daquela sessão para atribuir a espera ao provedor, à televisão ou à rede.

A C49 apresenta uma ficha local do canal com nome e provedor. Valida o escopo da sessão, o perfil, a origem, o tipo e o identificador. Quando o provedor anuncia suporte a fontes, **Escolher fontes** pode ser usado com a descrição ainda pendente. A ação mantém a escolha manual na origem selecionada. **Todos os add-ons** amplia explicitamente a consulta. O atalho esportivo continua restrito à origem selecionada. A rota nativa de servidor e os conteúdos convencionais seguem o fluxo próprio.

O carregamento de descrição de um canal elegível usa a origem exata e um cache separado, com até 64 entradas, validade de até cinco minutos e compartilhamento de leituras simultâneas. Não usa a equivalência de `tv` com `series` do catálogo de vídeos. A ficha verifica o tipo e o ID da resposta. Os canais que só fornecem fontes incorporadas ainda precisam dos metadados compatíveis. Quando o provedor anuncia fontes diretas e não entrega nenhuma, o seletor também verifica se há fontes incorporadas já em cache.

Quando o diagnóstico de add-ons está ativo, há etapas para a ficha utilizável, a consulta da descrição ou seu atendimento pelo cache, a entrada no seletor e a primeira fonte disponível no modelo. A ficha e o seletor usam marcos de tempo distintos para excluir a leitura da ficha pelo usuário. Não são medições do primeiro quadro de vídeo. A consulta de descrição inclui o tempo de espera do serviço, sem decompor o tempo de fila da conexão. Os registros usam a identificação local da origem e o código da versão.

### Esportes do dia

A agenda continua opcional por perfil, com [grade XMLTV](https://github.com/riverpso/epg), horário local, limite de seis consultas por hora por instalação, reaproveitamento da grade e recuo entre falhas. O filtro de texto pesquisa equipes, competições e emissoras. Há contagens para Todos, Futebol, Basquete, Outros e Neste horário. A classificação é aproximada. O título da partida e a competição aparecem separados quando o formato permite. Horário previsto não comprova transmissão ao vivo, placar ou minuto de jogo.

Os canais locais vêm do catálogo atual, do conjunto em memória de até 2.000 registros visitados ou pesquisados, dos favoritos e dos recentes. **A instalação de um add-on por si só não comprova a existência de uma emissora nele.** Ao escolher um evento com alternativas, use a busca do provedor e confirme **Consultar catálogo**. Se ele só oferecer navegação, abra seu catálogo e a categoria adequada. Volte à agenda. A correspondência exige uma emissora compatível preservando números e região. As opções são agrupadas por origem sem eliminar IDs distintos. Um resultado atrasado de outra solicitação ou de perfil trocado não deve alimentar a lista. Foco e digitação não disparam pesquisas de canais. A agenda não testa links de transmissão em segundo plano.

### Biblioteca e Favoritos

Em **Biblioteca → Canais → Revisar canais antigos**, escolha um registro antigo e confirme o canal correspondente. A opção também aparece na visão com séries para itens elegíveis. Se faltar uma origem segura, favorite primeiro o canal em TV ao vivo e depois selecione o favorito na revisão. Quando a origem é conhecida, o vínculo exige a mesma origem. A operação grava o vínculo e o favorito local juntos. Desfazer o vínculo volta a mostrar o registro original e preserva o favorito até que seja removido separadamente.

Essa revisão é deliberada porque `tv` também pode designar uma série real. Não há conversão por nome ou logotipo, exclusão na nuvem ou reimportação automática de um favorito removido. Cada perfil tem sua própria seleção. Itens externos de serviços de acompanhamento continuam fora dessa correção local.

## Evidência e validação

No [ensaio local](C49/validacao/reproducao-local.txt) com [modelos compilados](C49/validacao/Replay.kt), dois catálogos sintéticos tinham IDs sobrepostos. A consulta explícita manteve duas GE TV do BestCine e acrescentou uma da Fênix. A ESPN 4 apareceu nas duas origens e permaneceu separada da ESPN sem número. O conjunto misto passou de um filme, sete itens em Séries e um favorito para um filme, uma série legítima e sete canais, após seis confirmações e releitura das preferências em memória. Duas cópias históricas da grade produziram 202 e 145 eventos no dia analisado. Diferenças de programação e reprises dependem da grade.

Em um [ensaio adicional](C49/validacao/Perfis.kt) com dois perfis simulados e uma área comum de preferências em memória, a confirmação e o desfazimento dos seis canais foram repetidos 20 vezes. O mesmo identificador de canal associado a provedores diferentes nos dois perfis permaneceu isolado. O índice recebeu 6.000 itens distintos e 6.000 repetições em 60 páginas simuladas. Ao final continha [2.000 canais únicos](C49/validacao/perfis.txt). Isso testa o limite do índice local, sem chamadas reais aos provedores.

Os 27 testes isolados de biblioteca e TV passaram após recompilar os testes contra os novos construtores. O caso de descrição lenta usa uma resposta suspensa e oito leituras simultâneas. A elegibilidade foi confirmada antes da resposta e houve uma chamada simulada. Não houve uso de contas VIP ou medição física da P755 nesta etapa.

| Validação | C48 | C49 |
|---|---:|---:|
| Testes FullDebug aprovados | 4353 | 4364 |
| Recorte FullRelease aprovado | 984 | 995 |
| Casos Android da suíte principal | 106 | 107 |
| Atualizações com reinício | 6 | 6 |

O [primeiro laboratório](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52622144523) foi cancelado para usar a mesma matriz de comparação da C48. Esse primeiro laboratório não entra nos resultados. Durante a preparação local, uma execução do KSP falhou e outra execução iniciada antes do último ajuste encontrou uma referência ainda ausente nas classes compiladas. A compilação oficial usa a revisão completa em uma cópia limpa do repositório.

Na [primeira execução FullRelease](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52622134962), uma verificação entre 995 falhou. O relógio virtual do teste de busca não controla a indexação que roda em outro executor. A verificação lia o resultado ainda pendente. O [ajuste](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/55fc297feeb052ce9aafdb6aeada05d87c892aea) aguarda o término da busca e também exige que o índice receba o canal do provedor e seja limpo na mudança de perfil. Nenhuma asserção foi retirada.

Na [segunda execução](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52626708680), o teste de busca passou. O teste de origens HTTP recebeu 429 na porta reservada ao caso de sucesso. O efeito é compatível com a reutilização pelo sistema operacional de uma porta de um servidor encerrado durante o intervalo de proteção. O registro não permite comprovar a reutilização. O [teste corrigido](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/5b394749bfd22681cfc079f74cd49ebfe0f13ee6) cria um nome local exclusivo por cenário e o resolve em loopback. Dentro do cenário os dois servidores continuam usando o mesmo nome e portas diferentes. Em dez repetições de cada um dos três casos, **30/30** passaram, com uma única requisição efetiva em cada porta e respeito ao bloqueio da primeira. Nenhuma espera do aplicativo foi reduzida ou reiniciada para viabilizar o teste.

O laboratório Android executou o commit `5d671c3eb8e910dd796ba4d65f481d2428f976bc`. A diferença até o commit usado na distribuição é restrita a dois arquivos de testes JVM, `LiveTvPlaybackTest.kt` e `C33OriginTest.kt`. O código de produção, os testes Android, o fluxo de compilação e os scripts de ensaio não mudaram entre essas revisões.

Na bateria auxiliar local, a primeira montagem isolada do conjunto de testes não carregou o ambiente Android de testes e duas dependências de teste da Biblioteca. Após incluir o Android simulado do Gradle e as duas dependências, passaram 97 execuções (27 da Biblioteca e da TV, mais dez repetições dos sete casos de LiveTvPlaybackTest). São repetições para controle de estabilidade. No Gradle local, o recorte inicial de 60 testes passou. A rodada ampliada da revisão final passou nos 70 testes, sem casos ignorados. A contagem na tabela considera apenas os resultados oficiais do GitHub Actions.

Os conjuntos Debug e Release se sobrepõem. O [inventário JVM](C49/validacao/jvm.json) registra os casos novos e os ignorados. O teste de URL externa já ignorado na C48 depende de uma mídia externa e permaneceu ignorado. A [suíte Android](C49/validacao/interface.json) inclui o caso de dois provedores e a escolha pelo controle. Fora dela, foram conferidos 48 casos do seletor com 168 capturas geradas em 720p e 1080p, 8 verificações de navegação e 16 de requisições por intervalo. Os [seis testes de atualização](C49/validacao/reboot.json) verificaram a reabertura após reinício sem incidente de processo registrado. O laboratório usa pacotes de teste. A verificação do certificado de distribuição foi feita separadamente.

### Continuidade da reprodução

Foram analisadas [98 trocas sintéticas](C49/validacao/cenas.csv) entre as duas versões. A tabela resume as [medianas pareadas](C49/validacao/tempos.json) em milissegundos. A retomada usa áudio e vídeo juntos. O deslocamento visual negativo indica repetição. Cada linha resume 12 pares em ordens alternadas. As demais trocas incluem os ensaios de retorno e de auditoria. A última coluna conta as confirmações de equivalência na C49.

| Cenário | Casos por versão | Retomada C48 | Retomada C49 | Cena C48 | Cena C49 | Provas C49 |
|---|---:|---:|---:|---:|---:|---:|
| Direta sem reserva suficiente | 12 | 2083,0 | 2132,0 | -41833,46 | -41395,525 | 0 |
| Com atraso deliberado | 12 | 2940,5 | 2915,5 | 646,475 | 813,315 | 12 |
| Com trecho comum | 12 | 1972,0 | 2294,5 | 604,77 | 709,04 | 12 |

Na C49 houve 24 confirmações nos 24 pares elegíveis, assim como na C48. Com trecho comum, a diferença das medianas de retomada foi **+322,5 ms**. A C49 levou mais tempo em 9 de 12 pares. A mediana das diferenças por par foi +308 ms, positiva nas duas ordens de execução (+308 e +252 ms). Com atraso deliberado, a diferença das medianas foi −25 ms, mas a mediana das diferenças por par foi +158 ms. O resultado não demonstra aceleração. Em troca direta sem reserva, a diferença das medianas foi +49 ms. Estes tempos medem trocas durante a reprodução. A abertura da ficha e a entrada no seletor têm indicadores próprios.

Nos retornos individuais sem correspondência, a cena avançou 35,953 s na volta direta e 47,589 s após ida e volta. Com equivalência confirmada, o deslocamento visual de retorno foi +0,501 s. No ensaio de retorno com referência de relógio sem correspondência, foi −6,006 s. São observações individuais. No ensaio de falha 502 persistente da C49, a retomada levou 23,891 s e preservou a posição de reabertura de 142 s. Esses ensaios não simulam os servidores VIP.

Para reproduzir o cálculo, execute `python3 tempos.py cenas.csv` em `C49/validacao` e compare a saída com `tempos.json`. O CSV traz 72 trocas nos pares alternados, 12 nos ensaios longos, 10 em auditoria e 4 em execuções individuais.

Os tempos dependem do emulador e do agendamento. As diferenças não permitem prever o desempenho da TCL. Permanecem as limitações de troca direta sem reserva e de retorno sem trecho comum. Prefira verificar antes de trocar. Consulte os [retornos](C49/validacao/retorno2.csv) e os [ensaios VOD e HTTP 502](C49/validacao/vod.csv). A C49 não altera o algoritmo de continuidade, o buffer, a memória nativa, o DNS Cloudflare ou os limites de tráfego dos add-ons.

## Distribuição

[Compilação e testes](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52630037519) · [Laboratório Android TV](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52623548512) · [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52635477951) · [Publicação](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52635692434)

- SHA do código `5b394749bfd22681cfc079f74cd49ebfe0f13ee6`.
- SHA-256 do APK `4b9d9cd13934755de2deb6d67b60135ebeb021dfab5b5e8fdb4465d5e0dec043`.
- SHA-256 do certificado `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d`.
- [Conferência do download público](C49/validacao/public.json) com 72.897.009 bytes, assinaturas v2 e v3, alinhamento e certificado conferidos. Mesmas permissões e 28 bibliotecas nativas idênticas às da C48. O download público foi comparado byte a byte ao arquivo assinado.
- [Integridade dos dados anexos](C49/validacao/arquivos.sha256).

## Validação física recomendada

1. Instalar sobre a C48, sem apagar perfis ou dados. Se desejar iniciar uma medição limpa, salvar primeiro os registros anteriores e limpar apenas o diagnóstico.
2. Na ESPN do BestCine, comparar primeira abertura e retorno. Confirmar que o nome surge e testar Escolher fontes antes da descrição. Conferir favoritos e a ação Todos os add-ons.
3. Em Esportes do dia, buscar uma emissora no catálogo da Fênix, confirmar **Consultar catálogo**, voltar à agenda e comparar os provedores. Testar um evento com duas variantes da mesma emissora e conferir se só o canal escolhido abre.
4. No perfil com canais antigos, confirmar um vínculo e reabrir a Biblioteca. Verificar a mesma estrela em TV ao vivo, a ausência de duplicação em Séries e o isolamento do outro perfil. Depois conferir os demais canais.
5. Validar a troca verificada nos dois sentidos, a reprodução 4K e o próximo episódio. A disponibilidade de um jogo específico, a latência de serviços reais e o desempenho da televisão permanecem sujeitos à validação física.
