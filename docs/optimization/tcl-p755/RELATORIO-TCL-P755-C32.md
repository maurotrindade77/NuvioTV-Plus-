# NuvioTV Plus TCL P755 · Candidato 32

[APK FullRelease ARM32](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-32/NuvioTV-Plus-TCL-P755-Candidato-32.apk) · [Pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-32) · [Evidências](C32/validacao) · [Capturas](C32/capturas)

A C32 reúne os quatro ajustes do navegador de fontes e dos episódios com os novos diagnósticos de reprodução. A atualização sobre a C31 é compatível em pacote, versão e certificado. A instalação real do FullRelease na TCL continua pendente. A recuperação de erros persistentes e o recuo em uma troca de live sem correspondência continuam com limitações mensuráveis.

| Identificação | Valor |
|---|---|
| Branch de trabalho | `nuviotv-tv-p755` |
| Versão e pacote | `1.2.0-beta.4-tcl-c32` · 1117 · `com.nuvioplus.tv.tclp755` |
| Tag e código do APK | `tcl-p755-candidato-32` · [0299408e7e7e77baa2390956d175f7f72b5b45c4](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/0299408e7e7e77baa2390956d175f7f72b5b45c4) |
| Laboratório definitivo | [d7486e5cd3379ad830fc88aaf212fc688ca6687b](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/d7486e5cd3379ad830fc88aaf212fc688ca6687b) |
| Referência instalada no laboratório | C31 · 1116 · `5f47775ae8820f883f46441ae9de8c21ee380075` |
| APK publicado | 72.724.977 bytes · apenas `armeabi-v7a` · API mínima 24 e alvo 36 |
| SHA-256 | `2bfb70b03354d3b5e664a1bbed65a0f76cab1e7321478a3a61df49350aa8f1b2` |

O laboratório posterior à compilação mudou apenas testes instrumentados e os scripts que preparam o emulador e conferem a migração. O código de produção é idêntico ao da tag. O [recibo](C32/validacao/recibo.json) registra as 1.100 entradas de conteúdo comparadas com o APK sem assinatura, as 28 bibliotecas ARM32 idênticas às da C31 e o certificado. A assinatura v2 e v3 foi feita no ambiente protegido `tcl-p755-signing` pela tag `tcl-signing-v3`. A [publicação](C32/validacao/publicacao.json) contém um APK. O arquivo do rascunho e o download público foram conferidos byte a byte contra o assinado. O download público passou também por verificação do manifesto, DEX, alinhamento e assinatura.

## O que foi executado

| GitHub Actions | Resultado |
|---|---|
| [Compilação e testes JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51089240097) | FullDebug com 4.154 aprovados e um ignorado, FullRelease com 703 aprovados no recorte dirigido. Os 17 casos específicos da C32 e os 12 da C31 foram executados nas duas variantes. |
| [Android TV](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51125319484) | 92 execuções instrumentadas nos seis XML, incluindo 84 da suíte principal. 24 etapas de migração, 18 cenários regulares e 12 prolongados por versão nos ensaios de reprodução. |
| [Comparação pareada](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51140765627) | 72 trocas em 36 pares e um controle C31 adicional. |
| [Assinatura](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51149772199) e [anexo](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51150054896) | Validação do artefato de origem, certificado, revisão, digest e nome do arquivo. |

O único caso ignorado verifica a frequência de quadros de um MP4 de debrid externo e requer credenciais ativas. Não se somam suítes sobrepostas. Os testes de instalação são FullDebug em Android TV emulado x86_64, API 36. O controle foi instalado antes da candidata e os dados foram conferidos após atualização, reabertura e reinício em seis combinações, com política HTTP BLOCK, ASK ou ALLOW e opção ativada ou desativada. Foram verificados perfis, favoritos, recentes, retomada, permissões, DNS, buffers, controles e registros. O pacote de distribuição foi verificado separadamente.

## Fontes, abertura e próximo episódio

O controle é o APK da C31 e o código em `5f47775ae`. A referência de interface e IntroDB foi o oficial `1.2.0-beta.9`, ARM32, código 1088, revisão `7a344a8fb`, SHA-256 `6c0159d05a01dee972e3376ec7b06cc0f03122c877822a355d27ac052508d855`. É outro pacote. A comparação com ele foi de configuração e regras. Não reproduzimos uma sessão idêntica nos três aplicativos.

### 1. O topo da lista fica visível até a primeira navegação

A projeção já respeitava o índice da resposta. A âncora da primeira origem a responder ou da fonte ativa podia continuar focada após a entrada de cartões anteriores. O navegador manual passa a acompanhar o topo até o primeiro comando intencional. Depois, conserva a escolha durante a busca e valida a identidade, a geração e a disponibilidade no OK. Limpar ou aplicar filtro e recarregar reposicionam a lista sem tirar o foco do cabeçalho. A ordem da instalação também está disponível ao usar o cache. A indicação de reprodução segue a fonte ativa.

No teste com 126 resultados, C chegou primeiro, seguido por B e A com índices inversos. A projeção final A1…A11, B1…B58, C1…C57 colocava C1 na 70ª posição. O item focado passou de C1 para B1 e depois A1, o último da entrada bruta (índice 125). O teste confirmou a identidade do objeto selecionado. Remover um item entre pressionar e soltar OK não selecionou o substituto. Houve controle separado com instalações homônimas, índices empatados ou ausentes, filtros, origem extra e primeira opção indisponível.

[Antes de iniciar](C32/capturas/c32-INITIAL.png) · [Durante o vídeo](C32/capturas/c32-CURRENT.png) · [Outro episódio](C32/capturas/c32-EPISODE.png)

### 2. Pular introdução

O DEX da C31 tinha o IntroDB desabilitado. O oficial comparado o tinha configurado. A C32 configura o serviço HTTPS de leitura pública no job de distribuição e confere o construtor do repositório e o Retrofit compilados. O [verificador](../../../scripts/verify-tcl-introdb.py) não registra as constantes extraídas. A busca adicional envia identificadores de catálogo e números de temporada e episódio ao provedor, sem credencial privada. A confirmação real de um marcador para determinada edição depende do catálogo e do corte.

| Situação | Como interpretar |
|---|---|
| Serviço desabilitado | O provedor é omitido, como no pacote C31. Os capítulos locais e outros provedores têm regras próprias. |
| Sem marcador | A consulta pode ter sucesso e devolver somente créditos. A ausência confirmada não gera um tempo de abertura inventado. |
| Falha de consulta | Erro transitório, tempo esgotado ou identidade divergente não viram ausência permanente no cache. O filme ou episódio pode continuar. |
| Botão oculto | Mesmo com intervalo válido, a posição, a opção do perfil, o salto automático, o descarte e o temporizador afetam a exibição. Reabrir os controles pode reapresentá-lo dentro do intervalo. |

A consulta padrão pode entregar a abertura antes de acabarem as consultas auxiliares. O controlador só aplica o resultado da busca corrente do mesmo vídeo, com o mapeamento de episódio atualizado. A leitura do IntroDB tem limite de 8 s dentro dos 15 s da operação. Os capítulos continuam prioritários. Os testes cobriram intervalos em segundos e milissegundos, recapitulação, anime nas regras existentes, filme, cena pós-créditos, erro HTTP, cancelamento, posição no limite e retorno tardio.

Na amostra pública, dois episódios iniciais retornaram créditos sem introdução. O episódio `tt0944947` T01 E02 devolveu introdução de 6 a 105 s. O teste de contrato local usou Retrofit e uma única consulta, conferindo ausência em 5.999 ms, início em 6.000 ms e fim exclusivo em 105.000 ms. No teste de interface, um marcador sintético de 0 a 45 s aceitou um OK. A contagem funcional de dez segundos foi exercitada nas escalas 0, 0,5 e 1, incluindo a pausa com controles abertos. A evidência de interface é independente da amostra pública.

[Botão com intervalo ativo](C32/capturas/c32-intro.png) · [Casos de marcador](../../../app/src/test/java/com/nuvio/tv/ui/screens/player/C32IntroTest.kt)

### 3. Escolher fontes do episódio seguinte

Havia dois caminhos independentes. Um marcador de saída começando no fim ou depois dele podia atrasar o cartão até uma posição inalcançável. A ação padrão de continuar podia escolher o grupo preferido automaticamente. A C32 descarta o início inalcançável para essa decisão quando a duração é conhecida. Mantém um início válido mesmo se o fim do marcador exceder a duração. O cartão e o diálogo final oferecem uma ação manual com o destino identificado.

Com duração de 2.400 s e limite de 98%, a tabela mostra o primeiro instante permitido entre as seis posições testadas (2.300, 2.340, 2.352, 2.360, 2.395 e 2.400 s).

| Saída | C31 | C32 |
|---|---:|---:|
| Sem informação | 2.352 | 2.352 |
| 2.340–2.400 | 2.340 | 2.340 |
| 2.460–2.520 | Nunca | 2.352 |
| 2.400–2.500 | 2.400 | 2.352 |
| Saída e cena protegida até 2.390 | 2.395 | 2.395 |

A seleção usa metadados do sucessor disponível e o painel EPISODE. Ao intervir, a contagem e a pré-carga concorrentes são canceladas. Abrir a lista preserva o vídeo em curso. O comportamento automático continua disponível sem intervenção. As regras cobrem virada de temporada, numeração absoluta, vídeo incorreto ou duplicado, estreia futura, último episódio, filme, canal, sessão restrita, porcentagem, minutos e duração desconhecida.

No teste de interface, T05 E14 permanece indicado durante a escolha de T05 E15 com uma só opção. O fim do episódio, Voltar e a reabertura não iniciaram a fonte sozinhos. Em outro teste, o controlador de produção e o ExoPlayer usaram mídia e catálogo locais. Foram verificados cancelamento, reuso do resultado, identidade do vídeo iniciado após confirmação e histórico de tentativas. São percursos complementares. Faltam o percurso contínuo completo com add-ons reais, todas as combinações de pré-carga e a inspeção auditiva e visual das faixas na TV.

[Durante a contagem](C32/capturas/c32-countdown.png) · [Destino e vídeo atual](C32/capturas/c32-target.png) · [Diálogo final](C32/capturas/c32-end.png)

### 4. Cabeçalho de filtros

O raio de 4 dp era compartilhado com componentes internos. Os controles curtos agora usam 20 dp e os campos de áudio e qualidade usam 14 dp. A faixa de origens usa camadas concêntricas. A mudança preserva cartões, menus internos e a marca de seleção. Os dados sintéticos do cabeçalho incluem 126 opções, quatro origens, um nome longo e uma fonte ativa na posição 70.

| Emulador, fonte ampliada | Durante a busca | Busca concluída |
|---|---|---|
| C31, 720p | [Antes](C32/capturas/header-720-1.25-A-search.png) | [Antes](C32/capturas/header-720-1.25-A-ready.png) |
| C32, 720p | [Depois](C32/capturas/header-720-1.25-C-search.png) | [Depois](C32/capturas/header-720-1.25-C-ready.png) |
| C31, 1080p | [Antes](C32/capturas/header-1080-1.25-A-search.png) | [Antes](C32/capturas/header-1080-1.25-A-ready.png) |
| C32, 1080p | [Depois](C32/capturas/header-1080-1.25-C-search.png) | [Depois](C32/capturas/header-1080-1.25-C-ready.png) |

As [23 capturas](C32/capturas) incluem a escala normal. A e C identificam C31 e C32. O emulador está em inglês e os cartões são sintéticos. A legibilidade de títulos em português, a distância da tela, o recorte nas bordas e a resposta do controle físico continuam em aberto.

## Reprodução em comparação com a C31

O log distingue formato de entrada, tamanho informado pelo renderer, última leitura válida e idade. Uma leitura ausente continua desconhecida. O histórico reinicia por preparação. O campo de playlist distingue a conclusão da transferência e uma mudança aplicada. A troca registra motivo, margem e cancelamento sem imprimir o endereço. Isso ajuda a investigar um travamento com o log da própria TV. O indicador de avanço conjunto exige que os dois contadores aumentem com o player em reprodução. Ele não garante sincronia na saída HDMI nem mede o tempo de resposta do painel físico.

### Por que a recuperação permanece conservadora

Medições em milissegundos, do primeiro erro fatal ao avanço conjunto no emulador. São sessões sintéticas, com um mesmo player e potencialmente várias preparações. O primeiro 404 pode ocorrer bem antes do fatal.

| Cenário | C31 | C32 |
|---|---:|---:|
| Falha persistente | 23.448 | 23.478 |
| Segmento ausente | 23.436 | 23.184 |
| Tentativas esgotadas no ensaio prolongado | 23.404 | 23.494 |
| Segmento recuperado no quarto pedido, com um fatal anterior | 2.688 | 2.548 |

Nos seis ensaios persistentes, o intervalo da terceira espera não teve manifesto concluído nem nova janela aplicada antes do prazo. Uma decisão em paralelo, sem I/O, não teve sinal confiável para antecipar a nova tentativa. As esperas nominais são 2, 5 e 15 s. A tentativa inicial ainda salva o mesmo trecho quando ele volta. A [simulação](C32/validacao/recuperacao.json) com a fase da publicação anterior também permite refutar uma antecipação fixa. Bastou atrasar a publicação sintética em 1 s para o modelo perder a janela e arriscar aproximadamente 19 s adicionais. É um contrafactual, sem ganho medido.

A política da C31 foi mantida. A C32 não acrescentou sondagens de segmentos, redução de qualidade ou salto forçado. No cenário persistente foram 13 pedidos de segmento nas duas versões. No cenário de trecho ausente foram 13 e 14 na janela de 105 s, com cinco respostas 404 em cada uma. O número de segmentos depende do progresso e da fronteira da captura. A reativação do IntroDB é uma consulta de metadados separada. Não houve avaliação de tráfego numa conta VIP.

### Troca entre transmissões

A bancada identificou 8.632 marcas visuais nos 120 segmentos. A referência temporal é conhecida pelo gerador. O aplicativo não recebe os identificadores de cena. Em 12 posições reconstruídas da C31, a cena estava dentro da janela de destino, mas sobravam cerca de 2,35 a 3,03 s de vídeo publicado depois dela. Identidade de conteúdo e margem para continuar são verificações independentes. Os controles rejeitaram a repetição de um mesmo nome de objeto, relógios conflitantes de ±15,015 s, comando alterado e janelas sem vínculo. Mantiveram correspondência comprovada e atraso manual.

No ensaio prolongado cada troca teve mais de 60 s de observação. A diferença visual usa o primeiro marcador após o avanço conjunto e o último anterior ao comando. O sinal negativo representa repetição. O instante de ultrapassagem é contado desde o comando. A precisão depende da amostragem e o primeiro callback de quadro pode preceder o avanço conjunto.

| C32, percurso | Até avanço conjunto | Diferença de cena | Até ultrapassar a última cena |
|---|---:|---:|---:|
| A → B, sem correspondência | 2,298 s | −41,458 s | 45,641 s |
| B → A | 1,650 s | +35,911 s | 1,650 s |
| A → B → A, ida | 1,681 s | −42,334 s | 45,654 s |
| A → B → A, volta | 1,815 s | +47,422 s | 1,815 s |
| A → B, após pausa e atraso | 2,056 s | −5,464 s | 7,813 s |
| A → B, rede lenta | 1,734 s | −41,625 s | 44,769 s |

A diferença positiva pode significar perda de conteúdo. No primeiro percurso a C31 mediu 1,488 s até avanço, −41,833 s de diferença visual e 43,845 s até ultrapassagem. O resultado de uma única ida não autoriza concluir aceleração ou regressão. Não há compensação de 42 s. Não foi ativado pareamento por imagens, por relógio editorial isolado ou por URL. O resultado não cobre todas as combinações de DRM, anúncios, cortes editoriais e áudio separado.

### Buffering sem 404

A janela sintética de 20 segmentos de aproximadamente 3 s separa duas causas possíveis. Sem atraso, as duas versões não apresentaram nova espera. Na C32, atrasar a publicação e manter a leitura pendente produziu espera de 1.762 ms com reserva de 184 ms. Atrasar somente o corpo de um segmento produziu 3.660 ms com 126 ms. Na C31 foram 2.804 ms com 154 ms e 4.186 ms com 119 ms. Não houve 404 nem erro fatal nesses ensaios. Houve um evento de erro de carga na janela com publicação tardia do controle, preservado no [registro prolongado](C32/validacao/prolongado.json).

Na evidência física anterior, um incidente de live tinha respostas 404 separadas por cerca de 67 s, ainda com reserva. Outro tinha duas esperas de 1,476 e 3,756 s com reservas de 161 e 93 ms sem erro HTTP. Um controle VOD era saudável. Os registros são de versões anteriores à C31. A semelhança da segunda ocorrência com a bancada não identifica a causa no aparelho. Para separar origem, rede e reprodução na TCL, comparar disponibilidade de buffer, carga em curso, idade de playlist recebida e aplicada e o erro da mesma tentativa.

### Contraprovas e falhas preservadas

- O primeiro ensaio prolongado [51067169788](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51067169788) repetia HTTP 200 com a mesma lista por tempo suficiente para disparar a detecção de lista estagnada em ambas as versões. Para isolar atraso, a simulação passou a manter a leitura pendente até a nova publicação. O [novo ensaio](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51074646954) e os [18 controles comuns](C32/validacao/preliminares.json) são preliminares, com as revisões 058b82254 e ae7013237, anteriores aos quatro ajustes.
- No [primeiro laboratório integrado](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51096657715), uma conexão ADB foi encerrada e o comando de usuário não estava disponível após reiniciar. O script passou a aguardar o ADB e a confirmar inicialização, identidade dos APKs e dados.
- Nos dois ensaios [51104791690](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51104791690) o controle C31 chegou ao corte de 87 s sem comprovar retomada conjunta com segmento ausente. Na primeira tentativa houve mais um pedido entre a fotografia final do contador e a parada. Na segunda, o relógio de áudio sinalizou 296 ms após a fotografia. Ambas permanecem reprovadas. A [nova janela](C32/validacao/janela.json) de 105 s é comum às duas instalações e exige avanço conjunto depois do último erro. As falhas ocorreram em instantes diferentes entre as séries. O teste novo não reconstrói o tempo exato que faltou nos dois anteriores.
- Na [série final](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51125319484), a combinação BLOCK com opção desligada passou pela instalação, atualização e reabertura. Após a reinicialização o processo de instrumentação encerrou antes do resultado, sem pilha útil. A repetição exclusiva desse trabalho passou nas quatro etapas. Não há diagnóstico conclusivo da interrupção original.
- Interrompi [51137652941](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51137652941) durante o download lento de pacotes do FFmpeg, antes dos testes. A comparação completa rodou no mesmo código em [51140765627](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51140765627).

## Pares de troca e controle de qualidade

A representa C31 e C representa C32. Cada sequência ACCA e CAAC usou uma TV Android virtual descartável, com reinstalação entre as quatro etapas e os mesmos APKs de teste dentro de cada sequência. Cada etapa executou três repetições de três cenários. Os 36 pares comparam a primeira leitura em que ambos os contadores avançaram depois do comando. Valores em ms. A diferença é C32 menos C31 em cada par.

| Cenário | Pares | Mediana C31 | Mediana C32 | Diferença mediana | Mínima a máxima | C32 mais lenta |
|---|---:|---:|---:|---:|---:|---:|
| Atraso intencional | 12 | 1.443,5 | 1.565,5 | −4 | −498 a +977 | 6 |
| Sem vínculo | 12 | 1.250,5 | 1.347,5 | +147,5 | −795 a +477 | 9 |
| Com referência comum | 12 | 1.539,5 | 1.616 | +38,5 | −389 a +532 | 6 |
| Todos | 36 | 1.377,5 | 1.543,5 | +71,5 | −795 a +977 | 21 |

A diferença mediana foi −4 ms em ACCA e +252 ms em CAAC. O desvio absoluto mediano entre as diferenças foi 190,5 ms. Comparando só as passagens da mesma C31 por ordem, cenário e repetição (18 controles), a mediana foi −9,5 ms, com extremos de −657 a +971 ms e desvio absoluto mediano de 145,5 ms. Há risco de demora adicional, especialmente sem vínculo. As amostras são relacionadas e a ordem pesa no resultado. Não há base para prometer uma troca mais rápida. O número mediano de pedidos de segmento foi 19 nas duas versões. Em cada uma, as 24 trocas com referência tiveram vínculo verificado e as 12 sem vínculo ficaram sem correção forçada.

Nas 10.974 leituras ativas somadas das séries regulares, prolongadas e pareadas, formato de entrada e renderer indicaram 1920×1080 e velocidade 1×. Não houve formato ausente nessas leituras. O verificador rejeita 720p inesperado e detecta separadamente ausência, zero real, velocidade alterada, dimensão divergente do renderer e reutilização indevida entre tentativas. A resolução relatada não mede pixels efetivos do painel nem comprova ausência de quadros perdidos. A [tabela de trocas](C32/validacao/trocas.csv) inclui as perdas informadas, os tempos de cada etapa e a diferença de amostragem.

## Instalação e verificação na TCL

1. Instale o único APK da pré-release sobre a C31, mantendo os dados. Se o Android recusar, preserve a instalação e anote a mensagem. Não desinstale para forçar a atualização.
2. Confira perfis, favoritos, retomada, configurações audiovisuais, DNS e permissão HTTP. Abra uma série sem tocar no direcional até os primeiros lotes aparecerem. Depois navegue, filtre, volte e reabra. Confira o indicador de reprodução e o contraste com fonte ampliada.
3. Com salto manual ativo, use um episódio de edição conhecida com abertura. Teste o início e a retomada dentro e depois do trecho. Registre o perfil de preferências sem enviar dados pessoais. Compare com uma edição sem marcador.
4. Nos créditos, escolha fontes do sucessor, volte, reabra e confirme uma fonte. Confira episódio, histórico, faixa de áudio e legenda. Deixe passar uma vez sem intervenção para verificar sua preferência automática. Repita em uma série sem sucessor.
5. Teste VOD e uma sessão prolongada de live em condições conhecidas. Se travar, marque o problema e registre a hora, a duração e o log de reprodução da tentativa. Oculte links, chaves e dados de conta. A investigação depende de evidência nova do aparelho.

O escopo foi a edição TCL. Foram preservadas a C31 publicada, as demais linhas de desenvolvimento, DNS Cloudflare, buffers, codecs, autorização HTTP, CloudStream e MPV. Para reverter comportamento após distribuição, prefira corrigir em código de versão superior com o mesmo certificado, sem apagar dados.
