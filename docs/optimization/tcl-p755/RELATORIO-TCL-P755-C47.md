# NuvioTV Plus · C47 para TCL P755

A C47 reúne Biblioteca, canais e pesquisa com as correções de continuidade ao vivo e os diagnósticos de reprodução. A validação de laboratório é sintética. A confirmação no televisor do proprietário continua pendente.

## Revisões e rastreabilidade

| Referência | Identificação |
|---|---|
| Base C46 | `91d8d823ab1ed9ff82aaf10fa9abd8ff2929ea10`, código 1131 |
| Documentação da base | `1ef7bf02bd043ac2e37ab750b3035d2444d9716d` |
| Integração inicial C47 | `665256986a46f4ad307b39562115e2ba67497111` |
| Código da candidata | `460574a0431c7ee7d79cec2e2cb649e9f1af76cd`, código 1132 |
| Bancada e matriz documentadas | `207f8ef3191b6bc7f336bc8c031e6dff5a5bf9ed` |

A compilação e a bateria integrada usaram a revisão 460574a04. A comparação dedicada com a C46 usou 207f8ef31. O diff entre as duas revisões contém apenas documentação. O código do aplicativo, os testes, o Gradle, os scripts e os workflows são idênticos entre elas.

A conferência da transferência da Biblioteca cobriu os oito anexos externos, os 96 arquivos da transferência interna, o mapa de 41 arquivos e 2.030 linhas de referência. O protótipo de dez arquivos forneceu a estrutura inicial. A camada de favoritos, a proteção de perfil, a busca e a integração com as telas exigiram trabalho adicional. A integração foi feita em uma cópia isolada da branch oficial para preservar o trabalho anterior.

## Uso e decisões de implementação

- **Biblioteca**. Em Salvos, Filmes, Séries e Canais têm grupos separados com contagem e ordem de exibição. Tipos personalizados ainda ficam acessíveis. A classificação de um anime respeita a categoria da obra. O valor genérico `tv` em metadados de série permanece uma série. A rota de canal ao vivo transporta sua identidade original.
- **Canais**. Favoritos da TV ao vivo e Canais na Biblioteca usam a mesma lista local por perfil e vínculo de conta. Segurar OK alterna a estrela na TV. Na Biblioteca, segurar OK remove o favorito e restaura o foco num vizinho ou no seletor. O botão de detalhes também usa essa lista para canais identificados. Uma gravação expressa a intenção de adicionar ou remover e passa pela mesma exclusão mútua das visitas. Ver um canal não o torna favorito. Remover uma estrela não apaga a visita.
- **Legado**. Canais antigos com origem conhecida podem ser vinculados por confirmação. A gravação e o registro do vínculo ocorrem juntos. Dados sem origem segura permanecem disponíveis para revisão, sem escolher um homônimo pelo título. Uma origem desativada não é substituída por outra. Os favoritos locais não são publicados em contas externas. Com listas externas, Canais é uma seleção local separada. Não foi criada sincronização de favoritos de TV entre dispositivos.
- **TV ao vivo → Busca**. A quarta aba vem após Recentes. Pesquisa por texto, sem distinguir acentos e caixa, na página atual, em até 2.000 itens visitados em memória, favoritos e recentes. Exemplo de equivalência local entre HBO2 e HBO 2. Canais de origens distintas permanecem distintos.
- **Consultar catálogo**. Só aparece para catálogos TV ou channel habilitados que declarem busca e cujos argumentos obrigatórios possam ser atendidos. O texto digitado não dispara consultas remotas. Para pedir uma página, digite pelo menos duas letras ou algarismos, escolha uma origem, informe a categoria quando obrigatória e confirme. Paginação, quando disponível, é manual. Ao editar o termo, mudar de origem ou perfil ou sair da busca, a consulta pendente é cancelada ou sua resposta é descartada. O catálogo normal conserva a paginação anterior. Uma consulta lógica pode ter redirecionamentos e as tentativas previstas nas políticas de rede existentes.
- **Configuração**. Foram conservados o seletor de fontes da C46, as preferências de buffer de 15/45/5/3 s e histórico de 0 s, a memória nativa, o gerenciamento automático, o DNS Cloudflare e as proteções dos add-ons. Não há ativação automática de cache de vídeo, requisições paralelas ou aumento de memória. O limite de 200 MB é o valor observado na TCL, sujeito ao gerenciamento automático do dispositivo.

## Situação das 13 recomendações de reprodução

| Ponto | Entrega e limite de validação |
|---|---|
| Observador de troca verificada | A nova tentativa instala o observador antes da verificação. Ordem conferida também no APK publicado. |
| Avanço no retorno | O caminho protegido exige comprovação válida. A troca direta sem prova continua podendo avançar. |
| Liberação de áudio e vídeo | A liberação protegida exige o alvo exato e a correspondência vigente. Conferir a primeira imagem e o áudio na TV. |
| Durações HLS variáveis | O comparador considera grupos com durações diferentes. Exige um grupo completo dentro dos limites. |
| Abertura em 4K | Instrumentação e ensaio de intervalos concluídos. A causa da demora física e uma redução efetiva permanecem em investigação. |
| Causa das falhas | O diagnóstico identifica a fase, o tipo de problema e os códigos disponíveis, sem copiar mensagens arbitrárias da rede. |
| Falha recuperável ou interrupção | O registro acompanha a evolução da posição e a espera após a falha. Um erro de tarefa isolado não basta para concluir que houve travamento. |
| Retorno à fonte anterior | O player volta a oferecer a origem após a troca confirmada e valida o contexto antes de retornar. |
| Salto manual | A ação exige alvo válido e ganho mínimo, respeita a intenção do usuário e pode ficar indisponível. |
| Retenção de evidências | O histórico prioriza a maior espera e os marcos de abertura, troca e seletor dentro do limite existente. |
| Separação por versão | O histórico de add-ons agrupa por versão, origem e etapa. O incidente exibe o código da versão. O marcador v? identifica dados sem versão. |
| Resposta do seletor | O painel do player registra os marcos PICKER. O ensaio de indexação de canais é uma medição separada. A latência do controle na TV requer validação física. |
| Tempo de retomada | Foram comparados 12 pares por condição. A investigação continua pelas diferenças observadas e pelo tamanho da amostra. |

## Continuidade e recuperação

O caminho de troca verificada da C46 podia consultar o observador HLS antes de ele existir na nova tentativa. Na C47, a verificação acontece após a instalação e exige que a tentativa e o player continuem atuais. No arquivo classes4.dex da compilação de produção, o método de inicialização contém a atribuição em 0x92b0aa, a leitura em 0x92b0b4, o teste de posse e a chamada de validação em 0x92b0fa, antes do registro SCENE OBSERVER ATTACHED em 0x92b11c. A ordem estática não mede quantos usuários atingiram esse caminho.

Na troca verificada, as duas faixas ficam retidas na fronteira com o renderizador até a prova e a posição de busca coincidirem. Uma troca de contexto, prazo vencido, posição diferente ou perda do grupo bloqueia a abertura protegida. A revalidação confere, a cada nova janela, a identidade do grupo e sua posição no período em microssegundos. Uma âncora longa isolada não exclui um grupo de durações variáveis. A soma exata de dois a oito segmentos é uma pré-condição. O relógio ou a duração sozinhos nunca autorizam o alinhamento.

O retorno à origem exige identidade compatível com o canal, perfil e mídia. O salto manual revalida a publicação de variante única e o alvo, evita agir após pausa ou saída e exige um ganho mínimo de dois segundos. Mantêm-se a prioridade de recuperação na mesma fonte, os limites de 1.600 ms de validade e 800 ms restantes para confirmar, 12 pedidos e 2 MiB na sondagem. A troca direta ou recuperação de emergência continua sujeita a repetição ou perda de cenas.

O [ensaio de bancada](C47/validacao/LEIA-ME.md) cobriu 224 situações de barreira. Houve 12 liberações corretas e 212 bloqueios. As 16 alterações de classificação foram rejeições imediatas por mudança de janela. Os 24 alvos históricos foram preservados. As matrizes adicionais da transferência reproduziram 780 linhas de ida e 60 de retorno sem divergência do controle. Essas linhas incluem simulações e condições negativas.

## Comparação das trocas no Android TV

O [laboratório comparativo](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52507618180) concluiu os 20 trabalhos. A análise dos [98 comandos](C47/validacao/cenas.csv) contabilizou 49 por versão. Os três cenários abaixo têm 12 pares cada um, com ordens alternadas. O tempo é o intervalo entre o comando e a retomada conjunta observada pelo ensaio. A diferença pareada é a mediana das diferenças individuais. Ela pode ter sinal diferente da subtração das medianas das duas versões.

| Cenário | C46 mediana | C47 mediana | C47 menos C46 por par | P90 C46 → C47 | C47 mais lenta |
|---|---:|---:|---:|---:|---:|
| Atraso injetado | 2.138 ms | 2.294 ms | +121,5 ms | 3.280 → 3.451 ms | 7/12 |
| Trecho comum | 1.869,5 ms | 1.831,5 ms | +55,5 ms | 3.071 → 2.457 ms | 9/12 |
| Sem reserva | 1.772 ms | 1.926 ms | +126,5 ms | 2.187 → 2.088 ms | 7/12 |

Cada versão confirmou os 24 alinhamentos elegíveis de ida. A mediana das diferenças por par foi positiva nos três cenários. Não se demonstrou aceleração geral nem um custo fixo de 287 ms. A amostra de 12 pares por condição fica abaixo do objetivo de 30 para conclusões mais fortes. O ensaio chama a seleção do player. Os 24 acertos não equivalem a 24 acionamentos do botão de verificação pela interface da TV.

| Cenário e deslocamento em relação ao instante do comando | C46 | C47 |
|---|---:|---:|
| Ida direta sem reserva, mediana de 12 | −41,846 s | −41,842 s |
| Retorno sem correspondência | +36,576 s | +35,484 s |
| Retorno após ida e volta | +45,544 s | +46,665 s |
| Retorno com prova de conteúdo | +0,590 s | +0,528 s |
| Retorno somente com relógio | −5,498 s | −5,688 s |
| Ida com pausa explícita | +0,314 s | −5,688 s |

As cinco últimas linhas têm apenas uma observação por versão. Na C47, o ensaio com pausa registrou USER_INTENT. O tempo de conteúdo recuou 5,688 s nesse caso e avançou 46,665 s no retorno após ida e volta. Os dois pontos requerem atenção nos testes físicos. O [registro de retorno](C47/validacao/retorno2.csv) permite separar a referência do comando da referência visual. No retorno confirmado, o deslocamento visual foi +0,626 s na C47. A diferença para +0,528 s resulta do instante de referência usado.

Na ida longa sem reserva, sobravam 2,851 s depois da cena equivalente, frente a 31,5 s de margem exigida. Nos 12 pares, a mediana de reserva da C47 foi 2,730 s. O salto de cerca de 42 s ainda é possível em troca direta. O controle com hora, sem prova dos dados, também repetiu cena. Em uso esportivo com a fonte atual saudável, recomenda-se **Verificar antes de trocar**. Quando a verificação falhar, manter a fonte atual ou voltar à anterior, se disponível. A C47 não inventa o trecho ausente nem executa uma correção tardia automática.

## VOD, abertura em 4K e telemetria

No [ensaio de VOD](C47/validacao/vod.csv) com seis respostas 502, o player manteve o ponto de 142 s durante pausa e reconstrução, retomou em 23,820 s e reabriu em 143,582 s. Com um único 502 na comparação direta de intervalos, a C46 retomou em 1.612 ms e a C47 em 1.686 ms. Na [execução integrada](C47/validacao/integrado-vod.csv), seis respostas 502 resultaram em 23,714 s de espera e reabertura em 143,359 s. Com uma resposta 502 na comparação direta dessa execução, a C46 retomou em 1.699 ms e a C47 em 1.636 ms. As ordens relativas se inverteram entre as duas baterias. São observações individuais.

Na sessão física 3e0ff74d da C46, o primeiro quadro registrado chegou em 7,404 s e o estado pronto em 24,015 s. Os diagnósticos não demonstraram 28 travamentos percebidos. O registro eecb2e82 de HBO Xtreme tampouco documentou uma troca de fonte. A C47 registra marcos de abertura, posição, reserva e evolução após falha. Distingue término prematuro, falhas de intervalo, abertura, leitura e fechamento quando há evidência. Mantém causas desconhecidas sem inventar um código HTTP. Registra espera, progresso sem espera, conclusão da tarefa, mudança de tentativa e saídas inconclusivas. O histórico diferencia versões quando há identificação disponível e mantém registros antigos. As linhas de tempo de troca são divididas para preservar o marco PAIR. O seletor registra etapas da resposta e do foco.

Uma [bancada externa de MP4](C47/validacao/mp4.csv) executou 128 leituras com FFprobe em servidor local. Quatro passagens combinaram HEVC de 10 bits com indicação PQ e AAC 5.1, 1080p ou 2160p, índice no início ou fim, abertura ou busca até 3 s, HTTP direto ou 307 e aceitação ou rejeição dos intervalos não iniciais. Com intervalos válidos, houve 64/64 leituras com pacote de vídeo. O início direto exigiu um pedido com índice no início e três com índice no fim. Com redirecionamento em cada acesso, foram dois e seis. Nos 64 controles de recusa, somente os 16 inícios com índice frontal devolveram pacote. O teste conta requisições até a leitura do primeiro pacote, inclui o processo de teste e não decodifica nem mede a tela. A causa dos 24 s na TCL permanece aberta. Não há evidência para encurtar a reserva global ou prometer aceleração de 4K.

A busca local foi medida com 5.000 favoritos e 2.000 canais de páginas visitadas. Na [segunda rodada](C47/validacao/busca.csv), a construção do índice teve mediana de 16,42 ms e P95 de 126,07 ms. Para cinco textos, as medianas de filtragem ficaram entre 0,79 e 3,42 ms e o P95 entre 2,38 e 7,99 ms. O estudo separa reconstrução e digitação. Não mede latência de composição, memória ou quadros perdidos na TCL.

## Reprodução prolongada

O filme sintético em 1080p incluiu três comandos de reprodução. O tempo em reprodução e o avanço líquido da posição têm medidas diferentes. Os contadores de quadros e memória vêm da última amostra anterior à saída. Os [resultados de duração](C47/validacao/longos.json) registram os valores sem arredondamento.

| Medida | C46 | C47 |
|---|---:|---:|
| Tempo em reprodução | 2 h 44 min 57 s | 2 h 44 min 52 s |
| Avanço líquido | 2 h 40 min 00 s | 2 h 39 min 59 s |
| Tentativas | 1 | 1 |
| Contador de quadros no fim | 228.948 | 229.169 |
| Descartes acumulados | 811 | 647 |
| Memória PSS na última amostra | 406.288 KiB | 395.290 KiB |

Em quatro ensaios adicionais com mais de uma hora cada, dois por versão, a interrupção acumulada registrada foi zero. Um filme por versão em emuladores diferentes não demonstra ganho de desempenho na TV. A memória PSS abrange o processo e difere da meta de memória do buffer de mídia.

## Reprodução dos cálculos

Os scripts abaixo operam nos artefatos extraídos em subdiretórios com o nome de cada artefato. A pasta de cada execução deve ter o número da execução. A coluna digest em artefatos.csv usa o ZIP original do GitHub Actions. Os artefatos têm retenção limitada. As tabelas agregadas permanecem no repositório.

```bash
v="$PWD/docs/optimization/tcl-p755/C47/validacao"
work="$(mktemp -d)"
python3 -B "$v/cenas.py" "$LABS/52507618180" "$work"
python3 -B "$v/tempos.py" "$work/cenas.csv" > "$work/tempos.json"
python3 -B "$v/vod.py" "$LABS/52507618180" > "$work/vod.csv"
python3 -B "$v/vod.py" "$LABS/52506922961" > "$work/integrado-vod.csv"
python3 -B "$v/longos.py" "$LABS/52506922961" > "$work/longos.json"
python3 -B "$v/interface.py" "$C46_FIXTURES" "$LABS/52506922961" > "$work/integrado-interface.json"
mkdir "$work/video"
(cd "$work/video" && bash "$v/midia.sh" && python3 -B "$v/mp4.py")
```

LABS aponta para a pasta com as execuções. C46_FIXTURES aponta para a pasta tcl-android-fixtures extraída do controle C46. A bancada de vídeo requer FFmpeg com libx265 e FFprobe. O script gera somente mídia sintética e usa servidor local. O tempo de execução varia com a máquina.

## Validação, ocorrências e distribuição

| Etapa | Resultado |
|---|---|
| [Compilação e testes JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52506919037) | 4.344 FullDebug aprovados, 1 ignorado e 975 FullRelease aprovados na seleção de produção |
| Preservação dos testes da C46 | 4.327/4.327 em Debug e 958/958 em Release. Mais 17 métodos em cada conjunto |
| [Laboratório integrado](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52506922961) | 46 trabalhos concluídos com sucesso após a repetição indicada abaixo, incluindo preparação de mídia |
| Suíte principal Android TV | 105/105, incluindo os 104 métodos e cenários anteriores e o novo teste da quarta aba |
| Seletor e navegação adicionais | 48 e 8 verificações. 168 imagens nos dois tamanhos de tela, escalas e sentidos de leitura |
| Janela HLS e falhas consecutivas | 32/32 na bateria de pares da revisão final |
| Vídeo sob demanda | 64/64 em cada uma das três ordens da bateria estendida |
| Migração C46 → C47 | 6/6 combinações de BLOCK, ASK e ALLOW com DNS ligado ou desligado. Prontidão entre 6,910 e 7,120 s na execução integrada. Nenhum incidente de reinício registrado |
| Reprodução longa | Filme sintético com cerca de 2 h 45 min de reprodução na C47 e no controle. Quatro ensaios de uma hora aprovados |
| Integridade ARM32 | 28 bibliotecas nativas idênticas às da C46 e mesmas permissões |

Os [contadores de XML](C47/validacao/execucoes.json) somam 537 execuções no laboratório integrado. Incluem controles de outras versões e repetições. Não são 537 métodos distintos da C47. As migrações e alguns ensaios de duração usam saídas instrumentadas separadas. O [comparativo](C47/validacao/jvm.json) confere a preservação por classe e método. O único teste ignorado em Debug depende de um endereço externo real. Os testes de Android usam emuladores e não substituem um dispositivo ARM físico.

**Ocorrências**. O processamento Kotlin local foi interrompido durante os trabalhos. Uma referência inválida no menu da Biblioteca foi corrigida antes do primeiro envio. A compilação completa considerada para distribuição é a do GitHub Actions. Na [primeira bateria integrada](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52444434430), refillThenLoss no cenário C esgotou 40 s à espera do registro de fim de rebuffer antes da segunda falha. O diagnóstico indicava READY, sem erro registrado naquele instante. Não foi possível determinar se a primeira injeção realmente interrompeu a reprodução. O teste foi repetido sem afrouxar os critérios. A revisão final passou com a mesma instância do player, 1.594 ms de inatividade agregada e nenhum quadro descartado nesse caso. As alterações entre as duas revisões envolveram Biblioteca, página vazia e teste de busca. Não há evidência de que essas alterações tenham resolvido a oscilação de tempo.

Na bateria integrada final o GitHub [perdeu contato com o executor](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52506922961/job/162446973983) antes que o trabalho de VOD salvasse os resultados. Somente [esse trabalho](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52506922961/job/162571124900) foi repetido no mesmo commit. Os demais trabalhos bem-sucedidos foram preservados. Os [recibos dos artefatos de teste](C47/validacao/artefatos.csv) contêm identificadores e hashes de ZIPs temporários. O hash do APK abaixo refere-se aos bytes do arquivo publicado.

### Instalação sobre a C46

- [APK para TCL P755](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-47/NuvioTV-Plus-TCL-P755-Candidato-47.apk) · [publicação](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-47)
- [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52551937241) · [envio pelo GitHub Actions](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52552149152)
- Aplicativo `com.nuvioplus.tv.tclp755`, versão `1.2.0-beta.4-tcl-c47`, código 1132, ABI `armeabi-v7a`, 72.856.049 bytes.
- SHA-256 do APK `0367fec555980deddfe314f2cdfcd8674edf7422079b1900c6fd0e8109dc3b96`.
- SHA-256 do certificado `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d`. Um signatário, assinaturas v2 e v3, certificado igual ao da C46. O arquivo baixado pelo endereço público coincidiu byte a byte com o artefato assinado.

Instalar sobre a C46 sem desinstalar nem limpar dados. Os testes de migração verificaram o fluxo em emulador. A verificação de pacote e assinatura no APK ARM confirma os requisitos de atualização. A instalação física ainda precisa ser validada na TCL P755.

### Roteiro físico

1. Conferir versão e perfis. Verificar que as preferências de rede e reprodução foram mantidas.
2. Favoritar pelo catálogo, conferir Canais na Biblioteca e remover segurando OK. Repetir pela Busca, retornar à TV ao vivo e mudar de perfil. Conferir dois canais de mesmo nome de origens diferentes.
3. Testar a digitação de HBO 2 e HBO2. Em catálogo compatível, consultar uma vez, alterar o texto durante a resposta e verificar que os resultados anteriores não reaparecem.
4. Testar ida e volta entre 01 e 03 em ESPN e SporTV. Começar pela opção de verificação. Registrar o sentido, a opção usada, o que se ouviu e viu, a versão e o ID de sessão. Uma troca direta pede avaliação separada por poder saltar cenas.
5. Comparar o mesmo arquivo 4K no início e na retomada. Verificar o primeiro quadro, a espera até tocar e o salto para o próximo episódio. Guardar os diagnósticos sem compartilhar URLs pessoais.
