# NuvioTV Plus para TCL P755 · C51

[Baixar APK assinado](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-51/NuvioTV-Plus-TCL-P755-Candidato-51.apk) · [Publicação](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-51) · [Evidências](C51/validacao/)

A C51 reduz o trabalho necessário para montar as telas e permite abrir fichas elegíveis enquanto os dados opcionais ainda chegam. A atualização é compatível com a instalação da C50. Mantenha os dados e as preferências atuais da TV.

## O que mudou

- **Tela inicial.** O aplicativo reaproveita os índices das fileiras cujos itens permanecem os mesmos e descarta referências a cartões removidos. Origem, tipo, catálogo, idioma e preferências visuais participam da decisão de reaproveitamento. As verificações incluem itens duplicados e mudança de posição.
- **Biblioteca.** Os controles de foco acompanham os cartões montados pelo Compose, inclusive os que a grade prepara com antecedência. Ao voltar da ficha, o aplicativo rola até o cartão e aguarda sua montagem para recuperar o foco. No ensaio de 5.000 cartões, o foco chegou ao destino e o registro se manteve entre 1 e 100 controles nas quatro posições verificadas. Esse intervalo é um critério do teste, sem limite de 100 itens na Biblioteca.
- **Filmes e séries.** Quando a ficha principal já é utilizável e o enriquecimento opcional ainda está pendente após 200 ms, a tela pode exibir os dados iniciais. A leitura da preferência de áudio tem até 50 ms nessa decisão. Sem confirmação, com áudio original ou em fichas inelegíveis, continua a ordem anterior. A atualização tardia conserva a temporada selecionada e o progresso. A consulta de capas percorre os episódios uma vez. A retomada de um filme comum deixa de esperar por uma lista de episódios, mantendo a sincronização do progresso remoto.
- **Seletor.** A filtragem e as contagens usam menos estruturas temporárias. Os testes verificam as 256 combinações de presença de filtros e a ordem das opções. Os metadados de pedidos de imagens dos selos ficam em um cache de 64 entradas com descarte das menos recentemente usadas. As imagens continuam sob gestão do Coil.
- **TV ao vivo e Esportes do dia.** A busca só prepara o texto dos canais quando necessário. A prioridade de resultados exatos, por prefixo e demais correspondências permanece estável. Os filtros de esportes compartilham a contagem e reutilizam a programação até mudar o dia local, o fuso ou a lista de eventos. A condição de evento no horário continua acompanhando o relógio.

## Medições reproduzíveis

As colunas de CPU indicam milissegundos de processamento na thread medida com Java 17. As colunas de alocação indicam bytes alocados no intervalo. São medianas locais em dados sintéticos. Nenhum desses valores mede a RAM total do aplicativo. A memória residente, os quadros perdidos pelo Android, a rede e o tempo até o primeiro quadro na P755 exigem medição no aparelho.

| Operação | CPU C50 (ms) | CPU C51 (ms) | Bytes C50 | Bytes C51 |
|---|---:|---:|---:|---:|
| Tela inicial, índices de 40 fileiras | 1,055 | 0,441 | 363.800 | 132.608 |
| Seletor, montar 480 fontes | 64,606 | 48,543 | 10.645.448 | 8.908.856 |
| Seletor, 40 mudanças de filtro | 53,358 | 28,876 | 5.629.864 | 3.299.004 |
| Seletor, 7 lotes até 480 fontes | 68,241 | 61,821 | 11.241.064 | 9.335.140 |
| TV, preparar 2.000 entradas locais | 4,753 | 1,114 | 1.825.984 | 232.072 |
| TV, preparar e fazer a primeira busca | 5,533 | 6,240 | 2.355.128 | 2.051.048 |
| TV, 15 buscas com lista preparada | 25,480 | 4,714 | 8.633.080 | 435.064 |

A primeira consulta com lista nova variou entre as três execuções da JVM. Na amostra combinada custou 0,71 ms a mais de CPU e alocou 12,9% menos bytes. Em duas das três execuções o custo de CPU dessa primeira consulta aumentou. Com o índice já preparado, as 15 consultas alocaram cerca de 95% menos bytes, com os mesmos resultados na mesma ordem. O ensaio de fontes também confirmou igualdade na representação ordenada da lista. As medições de CPU variaram entre os processos.

- **Tela inicial.** Uma fileira mudou entre 40 fileiras de 50 cartões. O teste de índices compara os dois resultados 50 vezes antes das medições. Houve quatro aquecimentos e 11 rodadas alternadas com 100 atualizações por versão. A tabela mostra o custo por atualização.
- **Seletor.** Cada processo mediu a mediana de 15 repetições por operação depois de 12 de aquecimento. A primeira sequência intercalou C50, C51, C51, C50. A contraprova recompilou os três arquivos das duas versões com as mesmas opções e inverteu a ordem. A tabela usa a mediana das quatro medições de cada versão. Na contraprova isolada, o tempo de CPU para abertura e para carga progressiva subiu. A redução nas alocações se repetiu nos três cenários. O tempo percebido ao abrir o seletor na televisão permanece por medir.
- **Canais.** Os 2.000 registros sintéticos incluíram nomes acentuados, siglas e números. Cada uma das três JVMs alternou as versões em 15 rodadas medidas após 15 de aquecimento. A primeira busca foi por “espn 2”. Os 15 termos do teste de consultas sucessivas foram comparados por ID e posição.
- **Ficha.** Com o relógio virtual do teste, uma resposta opcional em 50 ms levou a uma apresentação única. Uma resposta em 2.500 ms liberou a apresentação inicial em 200 ms e completou a mesma consulta depois. Os tempos começam com os dados principais já presentes. Para 100 temporadas e 2.000 episódios sem imagens por episódio, a nova busca leu 2.000 entradas. A regra anterior, de uma varredura por temporada, exigiria 200.000 nesse caso.
- Para recalcular a tabela, execute `python3 compare.py` em [C51/validacao](C51/validacao/). Os programas Kotlin estão nas subpastas e usam os modelos do app. As versões antigas das funções de busca e dos índices foram extraídas da C50 com renomeação local para comparação. São ferramentas de ensaio fora da aplicação.

## Validação pelo GitHub Actions

[Compilação e testes JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52785381807) · [Laboratório Android TV](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52785386592) · [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52793101260) · [Envio do APK](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52793285428)

| Validação | Resultado |
|---|---|
| FullDebug | 4.419 aprovados, incluindo 25 novos |
| FullRelease, conjunto selecionado | 1.050 aprovados, incluindo os mesmos 25 novos |
| Conjunto principal no Android TV | 109/109, com todos os 108 da C50 |
| Seletor a 720p e 1080p | 48 execuções, 168 imagens verificadas por formato e dimensão, com variantes de tamanho e direção do texto |
| Navegação adicional | 8 execuções |
| Atualização C50 → C51 | 6/6 combinações de preferências com reabertura e reinicialização do emulador, sem incidente registrado nesses reinícios |

O monitor de execução recebeu um HTTP 503 temporário do GitHub e voltou a consultar o status sem repetir as tarefas. A comparação dos resultados XML por método preservou os testes aprovados da C50 nos conjuntos executados. O teste já ignorado no Debug que exige uma URL real externa permaneceu fora da contagem. Os ensaios de migração usam o aplicativo de laboratório. O certificado do APK de distribuição foi verificado separadamente.

### Controles de reprodução

Mídia sintética em emulador, uma execução por condição. Os tempos e as posições estão em milissegundos. A coluna de retomada mede a espera registrada pelo ensaio de busca dentro do vídeo.

| Condição | Respostas 502 | Retomada | Posição salva | Posição ao reabrir |
|---|---:|---:|---:|---:|
| HTTP 502 persistente | 6 | 24.398 | 142.000 | 144.061 |
| Busca direta | 0 | 1.473 | 142.285 | 143.763 |
| HTTP 502 transitório | 1 | 1.649 | 142.193 | 143.931 |

Esses controles servem para detectar regressões. O player, a política de recuperação da mesma fonte, HLS, 4K, áudio, legendas, diagnósticos FLOW, o buffer de 15/45/5/3 s com histórico de 0 s, a memória nativa e o DNS Cloudflare permanecem como na C50. As mudanças preservam as proteções contra excesso de requisições e os dados por perfil. O conjunto de execução da C51 priorizou interface, navegação, reprodução e atualização. Os estudos dedicados a fontes ao vivo dessincronizadas e à variação histórica de 67,5 ms ficaram em manutenção. Ainda pode haver repetição ou perda de cena ao trocar entre transmissões sem correspondência segura.

## Identidade e integridade

- Versão `1.2.0-beta.4-tcl-c51`, código `1136`, pacote `com.nuvioplus.tv.tclp755`, ARM de 32 bits.
- Código publicado em `80be21c0089ef79baa75b3260cd47c911454ce9d`, baseado na C50 `c4d094372ab83f4eaccaea4f7df645c056125967`.
- APK de 72.909.297 bytes. SHA-256 `bec38510a11a8f35ac9a4bf48f85824464cf8d3ce2a3fd7283c53843e728cf28`.
- Certificado SHA-256 `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d`, o mesmo da C50, com assinaturas v2 e v3 verificadas.
- As 10 permissões e as 28 bibliotecas nativas coincidem com a C50. O APK baixado do link público é idêntico byte a byte ao artefato assinado. A verificação incluiu alinhamento e revisão incorporada.

## O que conferir na TCL P755

1. Instale a C51 sobre a C50 mantendo os dados. Abra um filme e uma série longa, mude de temporada enquanto chegam as imagens e confira a posição de retomada.
2. Na Biblioteca, percorra várias telas, abra uma ficha, volte e confira o foco. No seletor, alterne os filtros enquanto as fontes ainda chegam.
3. Na TV ao vivo, compare a primeira busca e a digitação seguinte. Verifique Favoritos e Esportes do dia. Durante um episódio ou filme 4K, mantenha as preferências habituais para comparação.
4. Caso apareça uma demora, registre a etapa observada, o horário e, se disponíveis, os diagnósticos da C51. Diferencie a ficha inicial, a lista de fontes e o primeiro quadro.

Uma situação anterior merece acompanhamento caso uma ficha permaneça aberta durante mudança de perfil. A consulta de contingência ao TMDB iniciada antes da troca pode terminar depois dela. A C51 cobre o cancelamento e a mudança de perfil no enriquecimento normal. O caso específico da contingência durante troca de perfil permanece sem reprodução física.
