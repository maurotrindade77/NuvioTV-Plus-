# NuvioTV Plus para TCL P755 · C54

[Baixar o APK](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-54/NuvioTV-Plus-TCL-P755-Candidato-54.apk) · [Publicação](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-54) · [Mudanças sobre a C53](https://github.com/maurotrindade77/NuvioTV-Plus-/compare/bacd5083019269b16c67f74f5011fe28ea7e7b88...e42a42419c8b2fc77e80ac632ba3d690e9a0b3f8) · [Evidências](C54/validacao)

A versão **1.2.0-beta.4-tcl-c54** pode ser instalada sobre a C53. Mantenha o aplicativo e os dados existentes. O foco desta revisão foi diminuir alocações temporárias e trabalho repetido, principalmente na Home, no seletor de fontes e durante a reprodução. As medições são de laboratório. A experiência na TCL P755 física continua pendente de validação.

## Como usar os downloads

1. Abra **Biblioteca → Downloads**. A tela mostra o número de arquivos e o espaço ocupado pelos vídeos deste perfil. O espaço livre é o do armazenamento da TV.
2. Escolha **Em andamento** para exibir apenas os vídeos com posição local salva. **Mostrar todos** restaura a lista completa.
3. Use **Maiores primeiro** para localizar arquivos grandes. **Mais recentes** restaura a ordem de gravação. É possível combinar a ordenação com o filtro.
4. O botão do título continua da posição salva. **Do início** reinicia o vídeo. **Remover** informa o tamanho do arquivo antes da confirmação. O foco inicial nessa confirmação fica em **Voltar**.
5. Em fontes diretas compatíveis, continue mantendo a janela aberta durante o download. Depois de uma pausa ou queda de conexão, aguarde a rede voltar antes de retomar. Sair, cancelar ou trocar de perfil descarta a parte incompleta. A C54 mantém as regras de validação de endereço, tamanho, intervalo e ETag da C53. Não há fila em segundo plano.

## Alterações de desempenho

- **Início.** Cada catálogo aguardando dados apresentava oito cartões temporários. A nova montagem reutiliza os cartões da mesma origem enquanto a linha continua em espera. Título e índice podem mudar sem recriar as imagens temporárias. As linhas que saem da apresentação deixam de ser mantidas pelo cache.
- **Seletor de fontes.** A correspondência exata respeita a ordem das ocorrências duplicadas. Quando todas as linhas de um dos lados já foram associadas, não há substituições a resolver e cinco índices auxiliares são dispensados. A renovação de links ainda usa o caminho completo quando necessário. Os testes incluem inserções antes da seleção, remoções, filtros, duplicatas e substituição de URLs.
- **Player.** O relatório periódico do ExoPlayer e do MPV deixa de reconstruir listas de faixas vazias e copiar o estado para vídeos sem sessão de servidor de mídia. Permanece a consulta local de registro para detectar sessões tardias, assim como a limpeza de faixas antigas e os informes de sessões ativas.
- **Downloads.** A escrita agora agrupa fragmentos no mesmo bloco de 128 KiB que a C53 já usava. A verificação de espaço inclui os bytes pendentes. A taxa estimada recomeça após a retomada mesmo que uma pausa inteira ocorra entre amostras. A estante lê as posições fora da interface e ordena por data consultada uma vez por vídeo. Percorrer, filtrar e ordenar a lista carregada dispensa nova leitura de posição. A lista volta a ser lida ao terminar a reprodução, remover um arquivo ou falhar na abertura.

## Comparação de desempenho

Valores por execução da operação indicada. Bytes representam alocações acumuladas na thread medida, sem indicar o pico de RAM da TV. CPU em milissegundos representa o tempo de processamento da thread de teste. A primeira rodada compartilhou a máquina com outros trabalhos locais. A segunda foi executada em outra sessão de laboratório. Tempos absolutos da JVM variam com aquecimento, escalonamento e carga.

| Rodada | Operação | Bytes C53 | Bytes C54 | Redução | CPU C53 (ms) | CPU C54 (ms) |
|---|---|---:|---:|---:|---:|---:|
| 1 | Início | 721.856 | 469.472 | 35,0% | 1,87 | 1,25 |
| 1 | Fontes em lotes | 11.688.500 | 6.384.172 | 45,4% | 151,22 | 118,30 |
| 1 | Reordenação | 10.962.104 | 3.200.696 | 70,8% | 104,25 | 24,83 |
| 1 | Renovação de links | 36.485.404 | 35.141.184 | 3,7% | 433,05 | 269,56 |
| 1 | Cópias equivalentes | 10.859.720 | 2.875.640 | 73,5% | 89,84 | 12,80 |
| 2 | Início | 721.920 | 469.536 | 35,0% | 0,74 | 0,33 |
| 2 | Fontes em lotes | 11.688.036 | 6.384.352 | 45,4% | 30,00 | 22,41 |
| 2 | Reordenação | 11.137.112 | 3.201.032 | 71,3% | 18,22 | 7,91 |
| 2 | Renovação de links | 36.457.508 | 35.129.756 | 3,6% | 96,23 | 62,12 |
| 2 | Cópias equivalentes | 10.762.736 | 3.012.536 | 72,0% | 12,90 | 3,69 |

**Início.** Em cada ciclo de sete apresentações, oito de 32 linhas começam carregadas. Entram mais quatro por lote. A primeira montagem e as seguintes criam ao todo 672 cartões de espera na C53 e 192 na C54. O teste confere a igualdade dos índices de navegação e o esvaziamento do cache ao final. Cada número é a mediana de 11 medições alternadas com 70 ciclos por medição, após aquecimento. [Código e dados](C54/validacao/home).

**Fontes.** O cenário usa até 480 fontes de 11 origens. Cada operação reúne 24 lotes de chegada e retirada ou 12 lotes de reordenação, renovação de um quarto dos links ou cópias equivalentes. A ordem dos processos é C53, C54, C54 e C53. Cada processo executa 12 aquecimentos e registra a mediana de 15 repetições. A tabela resume os dois valores de cada versão por rodada. Todos os resumos SHA-256 da visualização final coincidiram entre versões por operação. A renovação parcial teve a menor economia de alocações. [Ensaio e dados](C54/validacao/streams).

**Player.** Em cinco repetições de 7.200 ciclos com servidor simulado e sem sessão registrada, as consultas locais a faixas passaram de 14.400 a zero por repetição e as consultas de registro permaneceram em 7.200. As alocações medidas nesse trecho passaram de 4.838.400 bytes a zero. O teste executa os ciclos em sequência e cobre apenas esse caminho do relatório periódico. Não representa uma hora de reprodução física, o tráfego HTTP ou o custo de decodificar vídeo. [Simulação](C54/validacao/player).

**Gravações.** O mesmo arquivo sintético de 16.777.549 bytes, lido em fragmentos de até 8.192 bytes, exigiu 2.050 chamadas de escrita no arquivo na C53 e 129 na C54. Redução de 93,7% na contagem observada com `strace -f -yy -e trace=write`. A verificação byte a byte passou nas duas versões. A contagem não mede gravações físicas na memória flash ou velocidade da internet. [Ensaio de gravação](C54/validacao/io).

**Rede.** Quinze cenários HTTPS em servidor local cobriram transferências completas, pausas, interrupções, mudanças de arquivo, sobreposição de intervalos, cancelamento, perfil alterado, respostas incompletas e HTTP 502. Os sucessos coincidiram byte a byte com o original. O ensaio usou um MP4 sintético de 1.092.835 bytes e uma cadeia TLS exclusiva da JVM de teste. Para reproduzir, use `sample.mp4`, um certificado local para 127.0.0.1 e sua chave, `server.crt` e `server.key`. Execute o servidor de teste e o cliente Kotlin em um diretório de laboratório. Nenhuma chave, credencial ou mídia do usuário integra as evidências. [Código e resultados](C54/validacao/probe).

## Testes de regressão e ocorrências

| Bateria | C53 | C54 |
|---|---:|---:|
| JVM FullDebug aprovados | 4.480 | 4.500 |
| JVM FullRelease selecionados aprovados | 1.111 | 1.131 |
| Android TV, suíte principal aprovada | 111 | 113 |
| Atualizações com reinício do emulador | 6 | 6 |

A comparação por nome e resultado preservou os casos aprovados da base. Há 20 novos testes em cada variante JVM e dois novos testes de interface. As contagens se sobrepõem. Um teste Debug que exige URL externa continua ignorado. A validação adicional teve 48 execuções do seletor, 8 de navegação e 168 capturas conferidas quanto a formato e dimensões. As seis combinações de política HTTP e DNS passaram pelas etapas de instalação anterior, atualização, reabertura e reinício sem incidente de encerramento registrado.

- Na [primeira compilação](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/53010053514), o teste de limpeza de diagnósticos do perfil esgotou sua espera de 10 s pela gravação de preferências. A [primeira execução Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/53010062711) foi cancelada. O teste JVM passou a observar a conclusão da migração real antes de ler e conferir os dados do perfil 2. O limite permaneceu em 10 s.
- No [laboratório da revisão seguinte, tentativa 1](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/53015735333/attempts/1), o teste `gridAndHistoryLeaveAnActiveTransmissionAlone` não encontrou a visita ao canal no histórico em 12 s. A [repetição no mesmo código](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/53015735333/attempts/2) passou sem alterar o tempo de espera. A origem dessa ocorrência isolada permanece em aberto. Vale verificar os canais recentes após assistir na TV.
- A compilação local parcial da tela encontrou uma referência ausente no pacote de recursos local anterior. O teste local do núcleo de downloads foi executado separadamente com 31 aprovações. A compilação Android completa e a execução dos controles no emulador pelo GitHub Actions passaram com os recursos da C54.

## Busca e recuperação de vídeo

Posições e tempos em milissegundos. O alvo era 142.138 ms. Há uma observação por linha em servidor controlado.

| Execução | Cenário | Respostas 502 | Retomada | Posição salva | Reabertura |
|---|---|---:|---:|---:|---:|
| C53 · comparativo | Busca direta | 0 | 1.521 | 142.347 | 143.980 |
| C53 · comparativo | HTTP 502 transitório | 1 | 1.695 | 142.153 | 143.713 |
| C54 · comparativo | Busca direta | 0 | 1.439 | 142.337 | 143.667 |
| C54 · comparativo | HTTP 502 transitório | 1 | 1.719 | 142.154 | 143.857 |
| C54 · suíte | HTTP 502 persistente | 6 | 23.781 | 142.000 | 143.257 |
| C54 · suíte | Busca direta | 0 | 1.367 | 142.380 | 143.442 |
| C54 · suíte | HTTP 502 transitório | 1 | 1.614 | 142.189 | 143.251 |

No comparativo, a busca direta levou 82 ms a menos e a recuperação de falha transitória levou 24 ms a mais. A amostra é pequena para atribuir essas diferenças à atualização. No teste de falha persistente, a reprodução retomou áudio e vídeo após seis respostas HTTP 502. Não há garantia de tempo máximo em servidores externos.

Em seis execuções alternadas, houve sete tipos de resposta exercitados por execução. As 12 leituras por intervalos receberam os 4.096 bytes esperados com dois pedidos por leitura. Mediana de três leituras após busca em servidor limitado a 64 KiB a cada 125 ms.

| Destino | C53 | C54 |
|---|---:|---:|
| Vetor de bytes | 6.115 ms | 6.114 ms |
| Buffer direto | 6.123 ms | 6.120 ms |

## Distribuição

[Compilação e JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/53016793591) · [Laboratório Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/53015735333) · [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/53142771149) · [Envio do APK](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/53142886455)

- Branch `nuviotv-tv-p755`, base C53 `bacd5083019269b16c67f74f5011fe28ea7e7b88`. Código compilado `e42a42419c8b2fc77e80ac632ba3d690e9a0b3f8`.
- Laboratório Android no commit `030e3bebcbd1a978240a98d15f2f96bf6b465d23`, Android TV SDK 36 x86_64 em modo Debug. A comparação Git confirma que o único arquivo alterado entre esse commit e a compilação final é o teste JVM `ProfileDiagnosticsResetTest.kt`. O aplicativo, os testes instrumentados e as configurações de compilação são idênticos.
- APK ARM de 32 bits `com.nuvioplus.tv.tclp755`, código 1139 sobre 1138, 72.929.889 bytes. Conferidos alinhamento, assinaturas v2 e v3 e origem da compilação. O APK baixado pelo endereço público coincidiu byte a byte com o assinado.
- SHA-256 do arquivo `5a5bbb4f25f42173148182bc4c2f26db73d60ff888a8a9546f3eea86a05bfc0f`.
- Certificado SHA-256 `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d`, o mesmo da C53. Mantidas as 10 permissões e as 28 bibliotecas nativas da versão anterior.
- A revisão preserva buffer 15/45/5/3 s, histórico de 0 s, memória nativa, DNS Cloudflare, limites dos add-ons, recuperação preferencial da mesma fonte e demais personalizações. Permanecem as limitações conhecidas de continuidade ao trocar transmissões dessincronizadas.

## Verificação sugerida na TCL P755

Instale sobre a C53. Navegue pelo Início enquanto chegam os catálogos e mova o foco no seletor antes do último lote. Confira um episódio com legendas, um filme 4K e um canal ao vivo. Volte aos Recentes para conferir o histórico. Na Biblioteca, pause um vídeo baixado, abra **Em andamento** e selecione **Maiores primeiro**. Confirme se a posição foi preservada e se a tela mostra o espaço livre. Não é necessário excluir arquivos para testar o aviso de remoção.
