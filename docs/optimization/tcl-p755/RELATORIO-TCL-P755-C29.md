# NuvioTV Plus para TCL P755 · Candidato 29

[APK FullRelease ARM32](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-29/NuvioTV-Plus-TCL-P755-Candidato-29.apk) · [Pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-29) · [Recibo](C29/validacao/recibo.json)

A C29 resolve um 404 reproduzível quando o servidor do segmento HLS exige a referência pública da página indicada pelo add-on. Duas falhas persistentes exigiram uma reconstrução a menos do player. A espera de cerca de 24 segundos e o recuo de cerca de 42 segundos entre transmissões sem correspondência ainda aparecem em laboratório. A origem dos episódios reais da TCL continua em aberto.

## Instalação e reteste

Instale o único APK sobre a C28, mantendo o aplicativo instalado e seus dados. Se o Android recusar, registre a mensagem antes de qualquer outra ação. O arquivo é exclusivo para `armeabi-v7a`, pacote `com.nuvioplus.tv.tclp755`, versão `1.2.0-beta.4-tcl-c29` e código `1114`. A C28 usava `1113`.

1. Reproduza o mesmo canal e a mesma fonte com as configurações habituais. Mantenha ativos os registros de consumo e incidentes. Registre o add-on e o horário à parte para distinguir Fênix TV de BestCine.
2. Se houver uma pausa, use **Marcar problema** e deixe o vídeo seguir por mais 30 segundos, se possível. Em **Ajustes → Reprodução → Log avançado de reprodução**, fotografe resumo, rede, eventos e saída. O nome do site e o conteúdo dos cabeçalhos ficam fora da informação nova.
3. Em rede, confira **Último 404 HLS**, origem, saltos e **Referer enviado**, **retido** ou **ausente**. Isso descreve o pedido que recebeu o último 404 da tentativa. Só o servidor pode confirmar por que o rejeitou. A marca de tempo começa na tentativa.
4. Em eventos, `PREPARE` identifica uma nova preparação, `REBUILD` uma reconstrução e `RENEW` a troca por uma fonte renovada. `DEFAULT` informa o ponto recomendado pelo destino, quando disponível. Esse ponto pode ser diferente da primeira imagem efetivamente vista.
5. Alterne fontes ao vivo na borda e após voltar 30 segundos. Observe o relógio da transmissão, o áudio e as imagens antes e depois. Confira também um filme ou episódio, pausa, retomada, legendas e saída. Verifique HDR e sincronismo com conteúdo compatível.

## Alterações e limites de segurança

- A base é a [C28](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/d974cacde72e384437e1ef0e931bf76bc150441a). [Código e regressões](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/9a42d2608) e [revisão compilada](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/c542a142f0452bb269e8dba6a07e9bc5408b68ba) pertencem à branch `nuviotv-tv-p755`.
- Em `MediaOriginPolicy.kt`, somente uma referência explícita elegível em leituras HLS GET/HEAD pode atravessar origens. Aceita a raiz HTTPS do domínio registrável ou seu `www`, validado pela lista de sufixos do Guava. Exclui IPs, valores ambíguos, credenciais na URL, portas explícitas, caminhos, fragmentos e parâmetros. A referência revela o domínio informado ao servidor de mídia. O destino precisa de HTTPS ou de origem e destino HTTP com permissão vigente. Na passagem da origem HTTPS para HTTP ela fica retida, mesmo com permissão. Cookies, autorização e cabeçalhos privados continuam isolados. A política de TLS e as permissões de reprodução foram mantidas.
- Em `PlaybackSourceRenewal.kt`, as tentativas 2 e 3 podem reaproveitar o player ocioso com erro HTTP de segmento 404, manifesto HLS ao vivo e transporte íntegro. Troca de rede detectada, consulta de renovação, transporte cancelado, posição de VOD, falha de janela ao vivo e esgotamento dessa faixa excluem a nova regra. As tentativas finais conservam a recuperação completa. O orçamento, espera do servidor e a recuperação antecipada de um segmento temporariamente ausente foram preservados.
- Em `HlsSourceHandoff.kt`, a correspondência comprovada continua prioritária. Quando o usuário escolheu atraso, a transferência considera as durações das duas janelas, inclusive se o destino for menor. Se o atraso não couber ou a margem for insuficiente, vale o ponto padrão. Ao acompanhar o ao vivo, durações iguais por si só deixaram de autorizar a cópia da posição. Um ensaio de 150 s para 60 s com atraso de 39 s passou de uma busca fora da janela, em 111 s, para 21 s. Sem prova de correspondência, esse cálculo preserva distância até o fim publicado, sem garantir o mesmo quadro editorial.
- O histórico armazena somente o último resumo 404 HLS por tentativa, com campo opcional compatível com sessões antigas. O registro fica vinculado ao início da chamada. O código não adiciona leituras preventivas, serviços externos ou coleta de URLs. Permanecem os ajustes anteriores de DNS, buffers, codecs e os demais players.

## Comparação dos leitores HTTP

[Dados das três implementações](C29/validacao/headers.csv) · [Teste isolado](C29/validacao/Compare.kt) · [Regressões no projeto](../../../app/src/test/java/com/nuvio/tv/ui/screens/player/C29PlaybackTest.kt)

O ensaio JVM usou dois servidores HTTP de loopback com permissão ativa, portas distintas, o contexto HLS e a referência sintética `https://example.org/`. O host de exemplo serviu apenas como texto. O leitor oficial veio de [NuvioTV dev e9b3c51ed](https://github.com/NuvioMedia/NuvioTV/commit/e9b3c51ed30a465669f9959badca8f7e3ff173cf). A bancada importou quatro arquivos da pilha de rede com o pacote renomeado. O controle avalia esses leitores isolados, sem executar o APK oficial completo.

| Servidor exige a referência pública | Oficial | C28 | C29 | Pedidos por execução |
|---|---:|---:|---:|---:|
| Mesma origem, direto | 200 | 200 | 200 | 1 |
| Mesma origem, após 307 | 200 | 200 | 200 | 2 |
| Outra origem, direto | 200 | 404 | 200 | 1 |
| Outra origem, após 307 | 200 | 404 | 200 | 2 |

Sem essa exigência os três leitores receberam 200 nos quatro trajetos. Os testes do projeto incluem também HTTPS, mudança para HTTP, isolamento de cabeçalhos, retenção de valores privados e cancelamento do registro ao fechar a tentativa. A primeira abordagem esbarrou no carregamento da lista de domínios do OkHttp em JVM sem contexto Android. A versão final usa Guava já presente no projeto. O teste TLS usa o IP contemplado pelo certificado de laboratório.

## Reprodução no Android TV emulado

[Execução e artefatos](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50909970307) · [36 medições](C29/validacao/ab.csv) · [Conferência](C29/validacao/conferir-tv.py)

Dois emuladores x86_64 API 36 executaram FullDebug com a mesma lista de hashes do material sintético. Houve uma execução de cada um dos 18 cenários por versão. Em todas as execuções houve progresso conjunto de áudio e vídeo e a amostra em reprodução registrou 1920 × 1080 a 1×. Não houve estado terminal observado. Os dois cenários de pausa por versão foram interrompidos deliberadamente. Não se infere qualidade perceptiva, ausência de quadros perdidos, sincronismo ou desempenho da TCL a partir desses dados.

| Cenário | Reconstruções C28 → C29 | Maior intervalo entre amostras de progresso conjunto C28 → C29 | Pedidos de segmento C28 → C29 |
|---|---:|---:|---:|
| Falha persistente | 2 → 1 | 25,074 → 24,068 s | 14 → 12 |
| Mesmo segmento sempre ausente | 2 → 1 | 24,133 → 24,119 s | 13 → 13 |
| Retorno no quarto pedido com indicação de espera | 0 → 0 | 0,322 → 0,377 s | 12 → 11 |
| Retorno no quarto pedido sem indicação de espera | 0 → 0 | 2,918 → 2,950 s | 12 → 11 |
| Troca ao vivo sem identificação comum | 1 → 1 | 1,209 → 1,955 s | 10 → 10 |
| Troca com segmentos comuns | 1 → 1 | 1,438 → 1,966 s | 18 → 18 |

Uma reconstrução é uma nova instância observada depois da inicial. Em trocas voluntárias a substituição faz parte da operação. Nos dois casos persistentes houve três mudanças de tentativa e três falhas do player por versão. A economia de instâncias não eliminou as reaberturas. No quarto pedido sem sinal houve nova preparação nas duas versões. Os contadores de pedidos abrangem segmentos, excluindo manifestos e outros serviços. O intervalo entre amostras é um indicador aproximado, sujeito à frequência de leitura e à carga do emulador.

Na troca sem referência, o primeiro ponto amostrado com áudio e vídeo foi **41,895 s anterior na C28 e 41,971 s anterior na C29**. O relógio do gerador permite essa conferência apenas no laboratório. Na troca com segmentos comuns, os desvios foram +0,389 e +0,263 s. A C29 teve intervalos maiores em várias trocas, por exemplo 1,616 → 2,818 s com atraso escolhido. Uma rodada por emulador não distingue variação de execução de regressão. O próximo ensaio deve alternar a ordem das versões no mesmo equipamento e repetir sob condições equivalentes. Não foi aplicado salto fixo nem redução da margem ao vivo.

## Validações e reprodução do ensaio

- Cloud local, 97 testes dirigidos FullDebug aprovados nas oito classes de [local.json](C29/validacao/local.json). A primeira execução intermediária de 58 testes teve três falhas na consulta de domínios. Os casos passaram novamente após a correção. Seis controles históricos do estudo da C28 conferidos.
- [GitHub Actions](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50909985562), 4.114 aprovações FullDebug e 591 FullRelease dirigidas. Um teste externo de taxa de quadros com um link real de debrid ficou de fora por depender de credenciais ativas. [Contagem e hashes dos XML](C29/validacao/testes.json). Os testes locais e do GitHub se sobrepõem.
- Android TV emulado, 84 execuções aprovadas nos seis XML da suíte de interface e integração. Mais 24 etapas em seis combinações de atualização com DNS ativo ou inativo e HTTP em bloquear, perguntar ou permitir. Os cenários conferiram três perfis, progresso, recentes, favoritos, permissões, consumo e preferências. Essa atualização usou o pacote de laboratório FullDebug. A instalação por cima do FullRelease ainda depende da TV.
- [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50917970214) pela tag confiável `tcl-signing-v3` e [envio](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50918139697). Configurações públicas de login e TMDB verificadas no APK pelo fluxo. A assinatura v2/v3 usa o certificado da C28. Os 28 binários ELF32 ARM coincidiram byte a byte com a C28. O APK publicado foi baixado pelo link público, comparado ao assinado e verificado de novo.
- SHA-256 do APK `e4cf88355f0e0d93d0a48f09be71a1c3e118058bbbfbb52f589aff8f5018874d`. Certificado `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d`. Tag `tcl-p755-candidato-29` em `c542a142f0452bb269e8dba6a07e9bc5408b68ba`.

Para repetir a verificação, use os scripts de [validação](C29/validacao/) com Python 3.11 ou posterior. Extraia `tcl-jvm-tests` para `jvm/` e os artefatos Android para `migrations/<nome do artefato>/`, respeitando o prazo de retenção do GitHub. Execute `conferir-testes.py DIRETORIO` e `conferir-tv.py DIRETORIO/migrations`. Para os APKs use `conferir.py DIRETORIO_BUILD_TOOLS_35 APK_C28 APK_C29 --receipt recibo.json`. O argumento opcional `--unsigned APK` também confere o conteúdo anterior à assinatura. A lista de hashes dos arquivos de laboratório está em [lab-artifacts.tsv](C29/validacao/lab-artifacts.tsv).

Para repetir a comparação de cabeçalhos, em cada checkout Plus da revisão publicada, execute a tarefa `:app:testFullDebugUnitTest` com `--tests '*PlaybackRedirectTest'`, `-PtclUnsignedRelease=true`, o script de inicialização `-I docs/optimization/tcl-p755/C25/lab/cp.gradle` e a variável `C25_WORK` apontando para uma pasta temporária existente. A tarefa precisa executar para gerar `testcp`. Use o mesmo cache Gradle para rodar `bash CAMINHO/header-check.sh CLONE_OFICIAL C28 PASTA_C28/testcp` ou a combinação correspondente da C29. O clone oficial deve conter a revisão indicada acima.
