# NuvioTV Plus para TCL P755 — Candidato 11

## Identidade e distribuição

| Item | Resultado |
| --- | --- |
| Branch | `nuviotv-tv-p755` |
| Base | `6edd7e69e47dea4a66af3c694cc4f1d90daa4bd9` |
| Revisão compilada e testada | `3947f54066c8135bfbdf1c264ffaea73b5f526e2` |
| Compilação | [GitHub Actions](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/47906333909) |
| Publicação | [GitHub Actions](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/47915425997) |
| APK | [NuvioTV-Plus-TCL-P755-Candidato-11.apk](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-11/NuvioTV-Plus-TCL-P755-Candidato-11.apk) |
| Identidade | `com.nuvioplus.tv.tclp755`, `1.2.0-beta.4-tcl-c11`, `1095` |
| Variante | FullRelease universal e minificado, `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64` |
| Certificado SHA-256 | `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d` |
| SHA-256 do APK publicado | `82d5f3e56dbe82b864355c67c0f5329f29854fd9f577aa0179e7db8f4af3e69e` |

A chave do C10 foi reutilizada no ambiente Cloud autorizado. O Actions compilou, verificou o APK e anexou ao pré-lançamento o arquivo assinado. A assinatura v2, o signatário único, a identidade do pacote, os quatro ABIs e o SHA-256 foram verificados. O arquivo baixado pelo link público passou pela mesma verificação de assinatura e pelo SHA-256. O GitHub aponta a tag `tcl-p755-candidato-11` para a revisão compilada.

## Execução

- FullDebug e seleção FullRelease executados na revisão compilada. `testFullDebugUnitTest` registrou 3896 testes, 0 falhas, 0 erros, 1 ignorado. `testFullReleaseUnitTest` registrou 357 testes, 0 falhas, 0 erros, 0 ignorados.
- A rodada local focada passou 87 de 88 casos. O caso restante passou isoladamente após completar a simulação do estado de reprodução. A compilação local de `:app:compileFullDebugAndroidTestKotlin` passou. O `emulator -accel-check` local retornou código 3, pois o ambiente Cloud não oferece virtualização `vmx`/`svm`.
- O executor Android TV no GitHub rodou 7 testes em API 36. O artefato inclui os resultados XML e a captura renderizada. [Relatórios Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/47919835718/artifacts/16106270509)
- O C11 foi publicado após os sete testes instrumentados passarem. Os commits posteriores à compilação ajustam o executor, as provas e a exportação da captura. Os arquivos de produção usados no APK são os mesmos.
- O pipeline verificou no FullRelease minificado a configuração pública de login e TMDB, os endpoints de notas extraídos da versão oficial pública com hash fixado, os campos `extractorOutput` e `subtitleSample` em `MatroskaExtractor`, a ausência da permissão do atualizador de APK e a revisão incorporada no pacote. O TMDB foi testado usando o cliente configurado no APK.

## Recuperação de reprodução

| Cenário | Alteração e evidência |
| --- | --- |
| A1. Fim sem erro em canal contínuo | A continuidade é estabelecida pelo canal com janela dinâmica e permanece durante a recuperação da mesma fonte. Um término suspeito entra no coordenador. O teste de política gera quatro notificações de fim, uma troca e uma busca dirigida, mantém o total em uma busca durante o cooldown após a abertura seguinte. O limite após reset também foi testado. O teste Android verificou `READY` em HLS dinâmico, entrega HTTP 200 de um TS curto, `ENDED` sem erro do ExoPlayer e um despacho de renovação até voltar a `READY` em live. |
| A2. VOD e fins legítimos | O detector exige evidência anterior de mídia longa e posição incompatível com a substituição curta. O teste verifica a posição do seek mais recente. Vídeo curto isolado e conteúdo sem evidência preservam o comportamento de fim e as proteções anteriores contra marcar assistido ou avançar episódio. `tv` continua significando série. Evento ao vivo de janela estática permanece elegível para fim natural. |
| A3. HLS saudável | A renovação reage a falha ou fim, e o watchdog reage a falta sustentada de progresso durante buffering. Reprodução saudável fica sem sondagem, busca periódica ou reconstrução introduzida pelo C11. O teste Android registrou zero despachos de renovação antes de trocar deliberadamente o HLS pela mídia curta. O teste do coordenador conta as buscas dirigidas em separado. |
| A4. Cache e URLs rejeitados | Histórico de links rejeitados tem tamanho limitado e contém hashes. Reabertura por URL repetido ficou bloqueada na renovação dirigida. Candidatos ambíguos e respostas `304` continuam sujeitos aos controles de equivalência e de cache. Os testes de recuperação, redirecionamento e isolamento de cache preservam mudança de origem e proteção de cabeçalhos. |
| A5. Rede e cancelamento | Testes com callback simulado verificam rede não validada, troca de rede, callback anterior, retorno e oportunidade limitada para mídia local. O teste HTTP cancela a leitura de um corpo em conversão Retrofit, observa o encerramento da chamada e contabiliza um pedido. O teste do coordenador consolida 15 chamadas de falha/retry em uma busca dirigida e cancela a busca pendente. |
| A6. Buffering sem progresso | O watchdog existente usa relógio monotônico, pausa, preview, seek recente e avanço de buffer/posição. Os testes exercitam a política de buffering e a recuperação existentes. A reprodução real com um servidor que sustenta o travamento fica como validação de campo. |
| A7. Comandos, posição e faixas | Os testes chamam o dispatcher para toggle em buffering e repetição de PLAY/PAUSE. O coordenador preserva pausa durante a espera, posição de VOD e janela padrão de live, e reaplica a seleção de faixas em reconstrução. O teste de reabertura do mesmo mídia usa três HTTP 404 e três 200 em seis pedidos, três `prepare()` simulados e zero consultas de fonte. O teste de continuidade cobre seek legítimo antes de nova falha. |
| A8. Cadência e recusa | O cooldown por fonte/sessão e `Retry-After` são mantidos em relógio monotônico entre incidentes. A implementação usa os intervalos 2/5/15/30/60 segundos e conserva os controles anteriores de TLS, DRM e recusas permanentes. |

A televisão do relato mostrou uma advertência dentro da mídia, seguida de buffering em outras tentativas. A causa no BestCine permanece desconhecida, assim como o código HTTP e eventual mudança de caminho ou IP. As simulações verificam mecanismos de recuperação e cancelamento sem acesso a contas VIP. A estabilidade audiovisual após vários avanços e retrocessos rápidos no Torrentio/TorBox ainda depende da TCL P755.

## Interface, memória, transporte e notas

| Cenário | Alteração e evidência |
| --- | --- |
| B9. Projeção | O painel **Trocar fontes** usa os mesmos filtros Add-on, Idioma e Qualidade da tela anterior ao player, com contagens sobre o conjunto completo antes da paginação de 100 fontes. Os testes JVM verificam projeção combinada e preservação de candidatos automáticos. A página de fallback Usenet continua separada. |
| B10–11. Ações e foco | O painel antes exibia o seletor de add-ons. Agora usa as duas linhas adicionais de filtro e abre na fonte em reprodução quando visível. Os rótulos Idioma e Qualidade passaram de 14 sp para 12 sp, com opções menores e contagens preservadas. As ações alteram estado local sem atualizar fontes nem preparar outra mídia. As provas Android percorreram ambos os painéis com D-pad, verificaram atualizações progressivas, foco inicial na fonte ativa do player e zero seleções ou recargas disparadas pelos filtros. [Captura dos filtros](TCL-P755-Candidato-11-filtros.png) · [XML](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/47919835718/artifacts/16106270509) |
| C12. Memória | Classificação reaproveita o sinal `isLowRamDevice` do Android junto de RAM e heap. Casos de sinal verdadeiro, falso ou indisponível foram testados. Os budgets TCL continuam associados aos mesmos níveis. |
| C13. Coil | O cartão e o prefetch de Continuar assistindo compartilham a identidade de imagem, incluindo blur e fallback. As provas Android exercitaram prefetch e cartão com blur, fallback e contagens do Fetcher do Coil, que medem trabalho do carregador de imagens. |
| C14. Preview | O dispatcher descarta preview abandonado na perda de foco, abertura de painel, fim cancelado de tecla e troca de tentativa ou fonte. O AAR Media3 resolvido usa parâmetros de scrubbing separados da ativação. Foi removida apenas a configuração de scrubbing inativa no caminho ExoPlayer. Sincronismo audiovisual com o controle e a TV permanece em validação. |
| C15. DASH | O teste JVM chama o `DashManifestParser` empacotado e verifica preâmbulos aceitos com declaração XML, comentários e subconjunto interno. O detector lê byte a byte com limite de 512 bytes, verifica aspas/comentários, rejeita DTD externa, HTML, JSON e XML truncado, e preserva o BOM de HLS. O leitor XML JVM rejeita a combinação de `]>` em comentário e `>` em entidade, exercitada separadamente no detector. A prova Android verificou o `DashManifestParser` e a resolução de segmento relativo pela URL final. |
| C16. DNS | Testes cobrem as 16 combinações de estados A/AAAA, descarte de resultados antigos, cache, suspensão e rotas alternativas. O painel mostra o primeiro endereço real de cada família, quando disponível, com os tempos e a rota do teste. A informação vem das respostas existentes, sem consultas adicionais. Cidade/POP por CHAOS TXT ficou fora do escopo. |
| D17. Notas | O C10 distribuído não continha as URLs de notas. O FullRelease C11 restaura as URLs públicas verificadas no APK oficial, conserva cache, coalescência e fallback do add-on, e não consulta localhost quando não configurado. O SeriesGraph devolveu HTTP 200, oito episódios da primeira temporada de Os Anéis do Poder e 7,3 no S1E1 (`tt9788618`). O proxy Cloud recusou o acesso ao endpoint primário. Os testes verificam alinhamento de temporada e episódio. Cartões e grade consomem o mesmo mapa. A exibição das duas superfícies com dados reais ainda aguarda a TV. |
| D18. Regressões | A suíte FullDebug e a seleção FullRelease incluem testes das políticas de transporte, HTTPS/HTTP, DNS e recuperação, incluindo desvios de origem e permissões. O APK passou pelas verificações de configuração pública, ausência do atualizador e membros Media3 usados via reflexão. |

Os recortes consultados na Multilaser foram classificação de memória, chave de imagem do Coil, intenção de reprodução, cancelamento de preview e leitura de preâmbulo DASH. As alterações são da branch TCL. CloudStream, o motor MPV, as configurações Cloudflare/HTTP, o fallback Usenet e as otimizações TCL de ExoPlayer foram preservados. O ajuste no arquivo compartilhado com MPV refere-se aos parâmetros inativos da instância ExoPlayer.

## Roteiro curto na TCL

1. Instale por cima do C10. Confirme login, Cloudflare e **Sempre permitir**.
2. Abra os filtros nas duas telas. Altere Idioma ou Qualidade em **Trocar fontes** enquanto o vídeo toca.
3. Abra o SporTV pelo BestCine e use por pelo menos 30 minutos, cobrindo o momento da falha relatada.
4. Confira um filme ou episódio BestCine, uma fonte TorBox e um canal secundário. Teste pausa, retomada, avanço, retrocesso e troca de episódio. Se houver suspensão ou perda natural de rede, observe a retomada.
5. Confira a grade e os cartões da primeira temporada de Os Anéis do Poder e rode o diagnóstico DNS sob demanda. Para relatar falha, registre a ação, o tempo aproximado e a mensagem ou foto.
