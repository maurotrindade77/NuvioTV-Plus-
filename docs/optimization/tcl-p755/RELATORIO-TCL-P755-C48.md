# NuvioTV Plus para TCL P755 · C48

Versão `1.2.0-beta.4-tcl-c48` · código 1133 · canal de testes ARM de 32 bits.

[Baixar o APK assinado](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-48/NuvioTV-Plus-TCL-P755-Candidato-48.apk) · [Publicação no GitHub](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-48) · [Evidências e reprodução](C48/validacao/LEIA-ME.md)

## Esportes do dia

A quinta aba de TV ao vivo fica depois de Busca. A ativação é opcional por perfil e conta. Selecione **Ativar agenda**, escolha Todos, Futebol ou Neste horário e confirme a linha com OK.

- **Abrir canal** usa um único vínculo local elegível quando o evento está na faixa de horário atual e a atualização teve sucesso. O canal segue para o fluxo normal de fontes. As preferências de reprodução e as confirmações de segurança continuam valendo.
- **Ver canais** permite escolher entre provedores ou emissoras. Para eventos futuros, passados, marcados como reprise ou com dúvida sobre o horário, a abertura é da emissora naquele momento. O aplicativo não grava partidas nem agenda a troca.
- **Buscar** deixa escolher um nome para preencher a Busca da C47. A pesquisa remota depende de confirmação. Um canal que não aparece pode ainda não ter sido carregado no catálogo, ter um nome diferente ou não fornecer o recurso de reprodução direto.
- **Desativar** desliga a consulta para o perfil. Nenhuma URL de mídia vem da programação.

A referência de experiência foi a navegação por evento no BestCine TV. A C48 usa uma implementação própria. O [projeto riverpso/epg](https://github.com/riverpso/epg) publica a [grade XMLTV Claro Brasil](https://raw.githubusercontent.com/riverpso/epg/main/epg-claro.br.xml.gz). Esta é uma fonte externa de horários, sem garantia de disponibilidade, direitos de transmissão, atualização de placar ou precisão de horários. A conexão com o servidor externo expõe o endereço IP da rede. O app não envia o perfil, as listas de canais, a busca ou credenciais de add-ons ao guia.

O filtro usa título, categoria e emissora. Há cobertura parcial, inclusive de futebol. Eventos com o mesmo título normalizado pelo leitor, intervalo idêntico e indicadores compatíveis são agrupados. Transmissões com grafia ou horários distintos podem aparecer separadas. A agenda trata fusos e virada do dia, e informa quando a consulta falhou. O intervalo é uma previsão de programação, sem confirmação de jogo ao vivo. As reprises sem identificação e alguns programas esportivos podem aparecer junto de partidas.

### Proteção das consultas

- O horário é atualizado localmente. A consulta ao guia ocorre com a aba ativa e permissão, com cache compartilhado por instalação. Nenhuma consulta depende de rolagem, foco ou renderização de um cartão. Não há imagens carregadas por evento. Uma chamada já iniciada pode terminar após sair da aba.
- Uma operação por vez, atualização condicional por ETag, janela de 10 minutos com dados e 30 minutos para grade válida vazia. Orçamento móvel de seis reservas por hora, espera crescente após falhas e respeito a Retry-After. Uma resposta indisponível interrompe as atualizações periódicas até ação do usuário ou nova visita e fim da espera.
- Leitura sequencial com limite de 6 MiB comprimidos e 40 MiB expandidos, sem seguir redirecionamentos, sem entidades externas, sem persistir a grade ou baixar ícones. O leitor exige horários explícitos com fuso, uma grade atual e o formato suportado.
- O índice usa a página atual, os canais visitados, favoritos e recentes. A correspondência exata normalizada conserva a numeração e a região. Exige origem instalada ativa, canal apto para persistência e suporte a streams para o tipo e identificador. A rota de esporte filtra a origem antes de criar tarefas e separa o cache de pesquisa da busca geral. A renovação por link rejeitado restringe-se à origem afetada. A seleção comum de canais continua disponível.
- O orçamento da agenda é distinto do tráfego de reprodução. A resolução de uma fonte pode exigir mais de uma transação HTTP. Só abrir a aba não faz varredura de add-ons, aquisição de manifesto ou sondagem de cenas.

## Continuidade ao vivo

**Verificar antes de trocar** inicia a sonda apenas no comando explícito. Abrir o diálogo mantém a origem, sem uma primeira verificação especulativa que poderia vencer enquanto o usuário decide. O retorno protegido continua priorizando manter a fonte saudável. Uma rejeição mantém a opção de desistir. A troca direta com aviso continua disponível quando cabível.

Para HLS MPEG-TS elegível, a verificação passou a usar o prefixo do último segmento publicado no destino como referência do relógio. Ele pode eliminar mais grupos concorrentes quando a janela avança. O prefixo sozinho não autoriza o salto. Permanecem a prova de conteúdo, unicidade, identificação e validade dos segmentos, revalidação da janela, reserva de reprodução e barreira de áudio e vídeo. A sonda mantém o teto compartilhado de 12 chamadas, 2 MiB e 1.600 ms, com 800 ms de validade mínima restante para iniciar a troca. Um segmento recém-publicado indisponível pode impedir a verificação. Não há tentativa adicional automática.

| Ensaio sintético de revalidação | Referência C47 | Referência C48 |
|---|---:|---:|
| Sem deslocamento | 32/32 | 32/32 |
| Uma publicação, grupo ainda inteiro | 24/30 | 28/30 |
| De zero a cinco publicações, grupo inteiro | 78/162 | 132/162 |
| Leituras de segmentos nas 32 verificações iniciais | 250 | 258 |

A matriz reproduzida com o código da candidata usa dois grupos, 16 posições, três referências e quatro condições. Nenhum dos 288 controles de duplicata, conteúdo modificado ou prefixo indisponível forneceu prova. As seis revalidações de cada verificação são correlacionadas. A matriz mede preservação da prova sobre corpos disponíveis. Não mede sucesso na internet ou frequência de trocas em uma partida real.

Em fontes com janelas distantes, a cena pode existir sem reserva para iniciar com segurança. O posicionamento padrão em trocas forçadas ou de emergência ainda pode pular ou repetir cenas. O app não inventa equivalência pela distância à borda nem executa salto posterior automático. A recuperação da mesma fonte continua prioritária.

## Início e retomada

A primeira criação de player sem instância anterior e sem transferência dispensa a espera fixa de 120 ms, mantendo a oportunidade de cancelamento. Reconstruções, transferências e novas tentativas preservam a espera de segurança. A mudança não explica por si a diferença de 121,5 ms entre as versões anteriores.

O registro local habilitado usa o ciclo de amostragem já existente para `START FILL` durante a preparação. Registra o tempo, bytes acumulados da visita, reserva de mídia, atividade de carga e contadores cumulativos de entrada de áudio e vídeo quando disponíveis. Os contadores não equivalem à duração das filas nem à primeira imagem visível. Falhas de tamanho da sonda ganham indicador `limit`. Não são registrados corpos ou endereços de mídia por essas mudanças.

A amostra física 4K anterior tinha 16,611 s entre quadro reportado e READY. A C48 não reduz o buffer para acelerar esse intervalo e não há medição física desta versão antes da instalação. Preservados o buffer personalizado 15/45/5/3 s, histórico de 0 s, gestão automática de memória, memória nativa, DNS do aplicativo com a personalização Cloudflare e tratamento de HTTP. Não há migração destrutiva de perfis, biblioteca ou favoritos.

## Comparação Android entre a C47 e a C48

O [laboratório Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52568839362) concluiu os 20 trabalhos. A referência é o código publicado da C47, `460574a0431c7ee7d79cec2e2cb649e9f1af76cd`. A execução usou `f8d96cacf82044367dde865fab3003c773d3b695`. Entre esse código e a candidata assinada mudaram somente um teste JVM e a descoberta de classes de teste no workflow. A árvore de produção e os testes instrumentados são idênticos. Os números abaixo vêm da nova rodada, inclusive os da C47.

### Retomada conjunta

Os [98 comandos](C48/validacao/cenas.csv) são divididos igualmente entre as versões. Os três casos principais têm 12 pares cada, com ordens de execução alternadas. O tempo vai do comando até a retomada conjunta de áudio e vídeo observada no ensaio. Para a coluna de diferenças, subtrai-se o tempo da C47 do da C48 em cada par antes de calcular a mediana.

| Condição | Mediana C47 | Mediana C48 | Diferença por par | P90 C47 → C48 | C48 mais lenta |
|---|---:|---:|---:|---:|---:|
| Atraso intencional | 2.043 ms | 2.352 ms | −153,5 ms | 3.548 → 3.183 ms | 5/12 |
| Trecho comum | 1.857,5 ms | 1.879 ms | +30 ms | 2.397 → 2.458 ms | 7/12 |
| Sem reserva | 1.739,5 ms | 1.749,5 ms | −267,5 ms | 2.506 → 2.205 ms | 5/12 |

Na primeira linha a diferença das medianas de cada versão é +309 ms. A [mediana das diferenças pareadas](C48/validacao/tempos.json) é −153,5 ms e varia de −322,5 ms em ACCA para +199,5 ms em CAAC. O atraso intencional corresponde a posicionar previamente o player na janela. A variação anterior de +121,5 ms era da comparação C46 → C47. Estes dados não demonstram uma redução consistente de latência. Os tempos de abertura de mídia e os de troca são medidas distintas.

### Continuidade da cena

O deslocamento abaixo usa como referência a posição no instante do comando. O sinal negativo indica repetição e o positivo indica avanço. Os testes de troca direta acionam a seleção de fonte sem percorrer o diálogo. A prova após o carregamento nesses casos é distinta da consulta opcional anterior ao comando de troca.

| Controle | C47 | C48 |
|---|---:|---:|
| Confirmações elegíveis com atraso e trecho comum | 24/24 | 24/24 |
| Ida direta sem reserva, mediana de 12 | −41,800 s | −41,871 s |
| Retorno sem confirmação | +36,361 s | +36,003 s |
| Retorno após ida e volta | +44,935 s | +44,465 s |
| Retorno com comprovação | +0,854 s | +0,963 s |
| Retorno com relógio incompatível | −6,202 s | −6,102 s |
| Troca com pausa | +0,429 s | +0,542 s |

Há uma observação por versão em cada uma das cinco últimas linhas. No retorno comprovado da C48, a [referência visual](C48/validacao/retorno2.csv) deu +1,084 s. No grupo sem reserva, a cena equivalente na C48 estaria a 2,724 s da borda, em mediana, para uma exigência de 31,5 s. Com a troca direta a cena ainda pode retroceder muito. Compensar por uma constante seria inadequado. Prefira a verificação antes da troca quando a origem ainda estiver reproduzindo.

### Interface, migração e recuperação de VOD

- **178/178 execuções Android** com resultado no XML do laboratório, incluindo controles das duas versões. [Suíte principal](C48/validacao/interface.json) com 106, seletor com 48, navegação com 8 e leitura de intervalos com 16. A conferência normalizou o nome do teste alterado de verificação HLS. O teste de controle remoto da nova aba usa uma agenda fornecida pelo teste. Focar o evento manteve o canal fechado e OK encaminhou a única origem compatível.
- **6/6 atualizações simuladas** com abertura, reabertura e reinício, sem incidente de encerramento reportado nos cenários. O [registro](C48/validacao/reboot.json) contém o último valor da primeira coluna do arquivo de prontidão de cada cenário. A migração emulada é complementar à conferência do certificado no APK público.
- O [teste VOD de HTTP 502](C48/validacao/vod.csv) na C48 com falha transitória na bateria de intervalos retomou em 1,686 s. Na suíte, o controle persistente com seis respostas 502 e reconstrução retomou em 23,818 s. A intenção mantida foi de 142 s e a reabertura ocorreu em 143,842 s. Os números são do arquivo sintético. Não medem a abertura 4K na TCL.
- Os oito arquivos do roteiro de regressão da C46, executado com o código desta candidata, corresponderam byte a byte ao [controle C47](C47/validacao/regressao.sha256). A [nova comparação de âncoras](C48/validacao/ancoras.csv) é um experimento complementar.

Na [matriz complementar](C48/validacao/matriz/volta.csv), sete das 30 condições produziram um destino exato na C48, contra seis na [simulação da C47](C48/validacao/matriz/volta-c47.csv). Várias linhas são negativas por construção. O caso adicional manteve o grupo 55–59 após três publicações e encontrou o alvo em 6.683 ms. Com o primeiro segmento perdido a prova deixou de valer. Nas [420 combinações de ida](C48/validacao/matriz/ida.csv) houve 14 opções de salto manual sob condições específicas e nenhum salto automático. Essa matriz local usa segmentos disponíveis em memória e relógio simulado.

### Solicitações sob carga

Além dos controles de origem da suíte, o [ensaio HTTP local](C48/validacao/agenda/result.txt) reproduziu a política real do leitor e do cache com MockWebServer.

| Situação | Consultas recebidas pelo servidor |
|---|---:|
| HTTP 503 com Retry-After zero, 3.600 chamadas em uma hora simulada e 12 recriações de cache com restauração do orçamento | 4 |
| 32 grupos de cache independentes, 24 chamadas simultâneas por grupo | 32 |
| Cancelamento do solicitante inicial e de 12 participantes, com 12 leitores restantes | 1 |

O teste de tráfego verificou que uma origem em espera após HTTP 429 permanece bloqueada. Ao abrir um canal por uma origem independente, o repositório limitou a resolução a essa origem. A agenda consulta seu próprio provedor. Esses números não representam os downloads de segmentos durante uma transmissão. As chamadas do ensaio ocorreram em rede local. A concorrência de vários perfis físicos, a velocidade do controle remoto e a disponibilidade de cada canal ainda devem ser observadas na TCL.

## Compilação e distribuição

- Branch `nuviotv-tv-p755`, tag `tcl-p755-candidato-48`, [código do APK](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/029d552e1527ee45c21ef7c1c02eebb83de181fd) `029d552e1527ee45c21ef7c1c02eebb83de181fd`.
- [Compilação e testes JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52575815487) · [Laboratório](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52568839362) · [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52582372857) · [Envio do APK](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52582544514).
- [Conferência da lista dos testes JVM](C48/validacao/jvm.json) por variante, classe, método e resultado. A execução FullDebug aprovou 4.353 testes, com 1 ignorado já presente na C47. O recorte FullRelease aprovou 984. Não houve falhas na execução final. Foram mantidos os casos aprovados da C47, com mais 9 no Debug e 9 no Release. Os conjuntos das variantes se sobrepõem.
- A [primeira tentativa](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52568833681) revelou que o servidor de teste usado como origem de sucesso ainda estava em espera por HTTP 429. O teste passou a verificar o bloqueio e usar outra porta para o caso independente. Na [segunda tentativa](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52571626588), o filtro de nomes não incluía a C48 na descoberta das evidências. O fluxo final exige as duas novas classes e conserva as anteriores. Nenhuma dessas tentativas forneceu o APK assinado.
- [Arquivo publicado](C48/validacao/publicacao.json) com 72.876.529 bytes. Pacote `com.nuvioplus.tv.tclp755` de código 1133, anterior 1132. Identidade do certificado igual à da C47, assinaturas v2 e v3 verificadas, alinhamento conferido, mesmas permissões declaradas e 28 de 28 bibliotecas nativas idênticas por SHA-256. O arquivo baixado pelo endereço público sem autenticação foi comparado integralmente com o artefato assinado.
- SHA-256 do certificado `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d`.
- SHA-256 do APK `921d0a5e7293066603de076702f2b107dc02d327aa6d95fcda3e74eb70cf89c3`.

## Teste sugerido na TCL P755

1. Instale sobre a C47 sem desinstalar ou apagar os dados. Confira versão, perfil, Biblioteca, Favoritos, configurações de rede e de reprodução. Guarde os diagnósticos anteriores antes de limpar somente os registros de teste.
2. Entre em **TV ao vivo → Esportes do dia**. Ative a agenda em um perfil e confirme que outro perfil mantém sua preferência. Confira o horário local, Futebol e Neste horário. Verifique o foco ao entrar, rolar, selecionar e voltar.
3. Experimente um evento em andamento com canal conhecido. Nos casos de duas origens ou nenhum vínculo local, confira as escolhas de emissora e a Busca. Teste a saída da aba e o retorno sem forçar atualizações repetidas.
4. Reproduza por alguns minutos. Na ESPN e no SporTV, teste **Verificar antes de trocar** da fonte 01 para a 03 e no retorno. Registre se a reprodução permaneceu na origem, se houve confirmação ou se ocorreu um recuo ou avanço. Separe a troca direta e a recuperação automática desses resultados.
5. Compare o mesmo conteúdo 4K na mesma fonte ao iniciar e ao retomar. Registre o tempo até ouvir áudio, ver a imagem em movimento e receber resposta do controle. Guarde os marcadores START, FILL, READY, SCENE e PAIR quando existentes, sem expor endereços ou dados privados.
