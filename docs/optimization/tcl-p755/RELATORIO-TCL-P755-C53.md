# NuvioTV Plus para TCL P755 · C53

[Baixar o APK assinado](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-53/NuvioTV-Plus-TCL-P755-Candidato-53.apk) · [Publicação no GitHub](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-53) · [Comparar com a C52](https://github.com/maurotrindade77/NuvioTV-Plus-/compare/f4d9d8e673118df84651d72b20eb225d7a27dad1...bacd5083019269b16c67f74f5011fe28ea7e7b88) · [Evidências](C53/validacao)

Instale a `1.2.0-beta.4-tcl-c53` diretamente sobre a C52. Mantenha o aplicativo e os dados instalados. Esta edição amplia os downloads da C52 e melhora a reação a falhas transitórias de rede. A validação física na TCL P755 permanece pendente.

## Como usar

1. Abra o seletor inicial de fontes de um episódio ou filme. Use **Baixar**, escolha uma fonte autorizada e selecione **Iniciar download**.
2. A tela indica o volume recebido, a velocidade aproximada e a estimativa do tempo restante quando há dados suficientes. A velocidade depende da fonte e da rede.
3. Se **Pausar** aparecer, use o controle da TV para pausar e escolha **Retomar download** para continuar. Se uma transferência compatível for interrompida, aguarde a rede voltar e confirme a retomada. Deixe a janela aberta.
4. Abra **Biblioteca → Downloads** no perfil original. Selecione o título para continuar na posição indicada ou **Do início** para recomeçar. O progresso local é independente do histórico na nuvem.

## O que foi alterado

### Integridade de downloads

A C52 encerrava a transferência ao perder a ligação. A C53 conserva a parte já recebida durante uma pausa ou interrupção elegível na janela aberta. Para oferecer a opção, precisa de um arquivo direto HTTPS com tamanho conhecido, progresso no corpo da resposta, anúncio de intervalos em bytes e ETag forte. O endereço e o validador ficam apenas na memória durante a transferência.

Cada confirmação explícita solicita os bytes restantes com `Range` e `If-Range`. O servidor deve responder HTTP 206, na mesma URL final, com o ETag, a posição inicial, o fim, o tamanho total e o tamanho da parte esperados. A gravação é interrompida diante de divergência, arquivo substituído, resposta completa no lugar do trecho ou corpo incompatível. O aplicativo não inicia novas tentativas de download por conta própria. Um segundo toque sem nova pausa não duplica a solicitação. O limite é de seis retomadas por transferência, com avanço entre elas.

Se o servidor recusar a continuação, o endereço expirar ou uma reabertura falhar antes de receber mais dados, pode ser preciso começar de novo. Sair, colocar o aplicativo em segundo plano, trocar de perfil ou cancelar descarta a parte incompleta. Não há fila em segundo plano. Permanecem a reserva mínima de 1 GiB, uma gravação por vez e o suporte a MP4, MKV e WebM compatíveis. TV ao vivo, HLS, DASH, DRM e fontes sem arquivo direto estão fora desse fluxo.

### Reprodução local

A posição passa a ser gravada a cada 15 s enquanto o player toca, ao pausar e ao sair normalmente. A tela não aguarda escrita em disco. A última posição enfileirada fica disponível para reabertura imediata. Uma gravação em arquivo temporário seguida de renomeação protege a posição anterior. A reprodução que termina limpa o ponto de retorno. A troca de sessão impede que uma gravação atrasada faça o usuário voltar para uma posição obsoleta. A remoção de um vídeo não recria a pasta por causa de uma gravação pendente. Falta de espaço, encerramento forçado ou desligamento ainda podem perder o progresso mais recente.

As posições armazenadas pela C52 permanecem legíveis. O arquivo salvo usa as faixas internas compatíveis com o dispositivo. A entrada no aplicativo e no perfil ainda pode exigir rede.

### DNS e recuperação da reprodução por streaming

- O diagnóstico manual pode reconhecer a reconexão mesmo quando é a primeira operação após o Android deixar de avisar sobre o retorno da rede. A consulta compartilha o limite de uma leitura local por segundo durante a lacuna. O resultado de uma leitura antiga é descartado se ocorrer uma nova perda de rede.
- A espera do player trata falhas temporárias ao consultar a conexão padrão e seus recursos. Quando a leitura da rota falha, a operação consulta o estado local outra vez após dois segundos antes de seguir a política existente. O cancelamento continua respeitado. O intervalo não é acrescentado ao carregamento de uma conexão consultada com sucesso.
- O DNS escolhido pelo usuário, o orçamento de tentativas HTTP e as proteções dos add-ons permanecem inalterados. A correção não resolve indisponibilidade do provedor ou transmissões com linhas do tempo diferentes.

## Validação e comparativo

[Compilação e JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52997745226) · [Laboratório Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52997756135) · [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/53004598496) · [Anexo da publicação](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/53004744899)

| Verificação | Resultado |
|---|---|
| JVM FullDebug | 4.480 aprovados, ante 4.453 na C52 |
| JVM FullRelease, seleção de regressão | 1.111 aprovados, ante 1.084 |
| Novos testes em cada variante | 27, com 10 de transferência, 7 de posição, 7 de recuperação e 3 de DNS |
| Suíte Android principal | 111 aprovados. Preservados os 110 anteriores. O novo teste usa o controle para reiniciar um vídeo salvo, renderizar o primeiro quadro e verificar a posição |
| Seletor e navegação | 48 execuções do seletor, 8 de navegação e 168 capturas conferidas em formato e dimensões |
| Migração C52 → C53 | 6 combinações de DNS e política HTTP, com reabertura e reinicialização do emulador, sem incidente de encerramento registrado |

O teste Debug que depende de uma URL externa continuou ignorado. A comparação das baterias preservou os casos aprovados da base. Os testes locais e as variantes têm sobreposição.

Na [primeira execução FullDebug](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52997745226/attempts/1), o JUnit registrou uma falha em `StreamLinkCacheDataStoreTest`. Uma gravação assíncrona de preferências do perfil 2 encontrou `FileNotFoundException` ao renomear um arquivo temporário. A [segunda execução](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52997745226/attempts/2) passou no mesmo commit, sem retirar testes. A limpeza concorrente da pasta de testes é uma hipótese. A causa exata segue em aberto. As seis migrações no emulador passaram.

### Reprodução das falhas em JVM

| Bateria nova com as mesmas entradas | C52 | C53 |
|---|---:|---:|
| Retorno silencioso, falha de leitura do estado de rede e perda de rota durante consulta de DNS | 0/3 | 3/3 |
| Consulta do estado de conectividade no player, cancelamento e espera | 2/7 | 7/7 |

As baterias locais mais amplas registraram 25 de 25 casos de posição, arquivos e transferência, 53 de 53 de recuperação do player e 63 de 63 de DNS. Na primeira execução local concorrente da C53, um teste de certificado do servidor de laboratório esgotou o tempo antes da conclusão do handshake TLS. O caso e toda a bateria de DNS passaram na repetição sem alterar os limites ou as exigências de certificado. Os sete testes novos do player e os três de DNS usam falhas simuladas do Android. Esses placares não representam uma taxa de interrupção na televisão.

### Respostas HTTPS controladas

Com servidor HTTPS de loopback e MP4 sintético, o cliente de download passou por 15 cenários. O arquivo direto, o redirecionado por HTTPS, o pausado manualmente e o retomado após um corte coincidiram byte a byte com o original. A retomada após corte pediu os bytes a partir de 32.768. O servidor alterado, o intervalo sobreposto e o retorno HTTP 200 na reabertura foram rejeitados. Cancelar a espera não criou pedido adicional. Também foram exercitados redirecionamento para HTTP, arquivo truncado sem suporte a retomada, ausência de tamanho, resposta parcial na abertura inicial, cancelamento, perda de vínculo de perfil e HTTP 502.

O teste usou confiança TLS exclusiva da JVM de laboratório. Os [cenários Kotlin](C53/validacao/Probe.kt), o [servidor local](C53/validacao/local.py) e o [resultado](C53/validacao/https-local.txt) documentam o ensaio. Para reproduzir, use um MP4 sintético maior que 128 KiB como `sample.mp4`, certificado de teste para 127.0.0.1 e chave em `server.crt` e `server.key`. Inicie o servidor e execute o Kotlin com as classes do aplicativo e confiança temporária na JVM de teste. Nenhuma chave foi incluída. A disponibilidade da retomada em um add-on real depende do servidor que entrega o vídeo.

### Busca e recuperação de vídeo

Tempos em ms para vídeo sintético e alvo 142.138 ms. As duas últimas colunas são posições no vídeo. Cada linha corresponde a uma execução individual.

| Execução | Cenário | Respostas 502 | Retomada | Posição salva | Posição reaberta |
|---|---|---:|---:|---:|---:|
| C52 · comparativo | Busca direta | 0 | 1.389 | 142.422 | 143.364 |
| C52 · comparativo | HTTP 502 transitório | 1 | 1.617 | 142.146 | 143.524 |
| C53 · comparativo | Busca direta | 0 | 1.440 | 142.359 | 143.235 |
| C53 · comparativo | HTTP 502 transitório | 1 | 1.631 | 142.188 | 143.620 |
| C53 · suíte | HTTP 502 persistente | 6 | 23.760 | 142.000 | 143.551 |
| C53 · suíte | Busca direta | 0 | 1.626 | 142.238 | 143.452 |
| C53 · suíte | HTTP 502 transitório | 1 | 1.534 | 142.216 | 143.276 |

O caso persistente força falhas antes de liberar a mídia. O teste exige a preservação do alvo pendente e a volta de áudio e vídeo. Na comparação direta com a C52, as diferenças foram de +51 ms na busca direta e +14 ms com HTTP 502 transitório. Há uma observação por cenário em cada revisão nessa comparação. Os ensaios não demonstram aceleração ou regressão sistemática. A melhoria comprovada nesta versão é o tratamento de estados de rede e a capacidade de retomar arquivos compatíveis. Não há garantia de tempo máximo em um serviço real.

Em seis execuções alternadas de leitura por intervalos, as 12 leituras entregaram os 4.096 bytes esperados, com duas requisições por leitura. Cada execução conferiu sete tipos de resposta. O servidor de teste foi limitado a 64 KiB a cada 125 ms. Os resultados não medem a velocidade de uma conexão doméstica.

| Mediana de três leituras após busca | C52 | C53 |
|---|---:|---:|
| Vetor de bytes | 6.108 ms | 6.107 ms |
| Buffer direto | 6.113 ms | 6.111 ms |

## Distribuição e personalizações

- Branch `nuviotv-tv-p755`, código `bacd5083019269b16c67f74f5011fe28ea7e7b88` sobre a revisão publicada da C52 `f4d9d8e673118df84651d72b20eb225d7a27dad1`.
- Pacote `com.nuvioplus.tv.tclp755`, versão interna `1138` após `1137`, ARM de 32 bits. APK de 72.933.985 bytes.
- SHA-256 do APK `1f9fd24dc1c76da28c35abee7ce26a567d9da74a2c8071846cb8b22529a525ef`.
- Certificado SHA-256 `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d`, igual ao da C52. Assinaturas v2 e v3, alinhamento e revisão conferidos. O arquivo público foi baixado novamente e comparado byte a byte com o assinado.
- As 10 permissões e as 28 bibliotecas nativas coincidem com as da C52. Foram mantidos o buffer personalizado de 15/45/5/3 s, o histórico de 0 s, as preferências de memória e DNS, a recuperação prioritária da mesma fonte e os recursos de Biblioteca, TV ao vivo e Esportes do dia.

## Teste sugerido na TCL P755

Instale sobre a C52 e confira os perfis e downloads antigos. Em um vídeo local, avance alguns minutos e pause. Reabra para conferir o ponto salvo e teste **Do início**. Em uma fonte autorizada compatível, pause e retome um arquivo pequeno. Confira se o vídeo toca e se os demais perfis continuam isolados. Em streaming, confira um episódio com legendas e um filme 4K. Se houver falha, registre a etapa, a fonte e o horário sem compartilhar credenciais.
