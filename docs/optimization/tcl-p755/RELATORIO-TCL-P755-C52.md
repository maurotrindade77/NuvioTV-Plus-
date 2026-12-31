# NuvioTV Plus para TCL P755 · C52

[Baixar o APK assinado](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-52/NuvioTV-Plus-TCL-P755-Candidato-52.apk) · [Publicação no GitHub](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-52) · [Comparar com a C51](https://github.com/maurotrindade77/NuvioTV-Plus-/compare/80be21c0089ef79baa75b3260cd47c911454ce9d...f4d9d8e673118df84651d72b20eb225d7a27dad1) · [Evidências](C52/validacao)

Instale a `1.2.0-beta.4-tcl-c52` sobre a C51 sem desinstalar ou apagar dados. As mudanças se concentram em recuperação da rede, leitura de vídeo progressivo e downloads voluntários por perfil. As preferências de reprodução atuais continuam valendo. O desempenho na televisão física ainda precisa ser avaliado.

## Como baixar e reproduzir na TV

1. No seletor inicial manual de um filme ou episódio, use **Baixar** na fileira de controles. Escolha a fonte e confirme em **Iniciar download**. Se o aplicativo escolhe a fonte automaticamente, abra a seleção manual.
2. Mantenha o aplicativo e a janela de progresso em primeiro plano. **Cancelar**, sair da janela ou mudar de perfil interrompe a transferência. Não há retomada de um arquivo parcial.
3. Volte à **Biblioteca**, na área de itens salvos, e escolha **Downloads** com o mesmo perfil. Selecione o título para assistir. Para liberar espaço, use **Remover** e confirme **Remover da TV**.

O player de arquivos locais lê pelo dispositivo com Media3, oferece retrocesso e avanço de 10 segundos e guarda a posição local ao sair normalmente. Ao terminar, a posição volta ao início. Não atualiza o progresso na nuvem nem consulta add-ons para tocar o arquivo. Só as faixas incorporadas e suportadas ficam disponíveis. A inicialização do aplicativo, a autenticação e a seleção de perfil ainda podem exigir internet.

### Compatibilidade e armazenamento

- Use apenas arquivos autorizados para download. O suporte é para URL HTTPS direta de filme, anime ou episódio, fora da sessão em grupo. Exige resposta 200 de arquivo inteiro, sem compressão de transporte, tamanho conhecido e assinatura inicial de contêiner compatível com MP4, MKV ou WebM. Uma extensão no nome não é suficiente.
- TV ao vivo, HLS, DASH, reprodução externa, torrents sem arquivo direto, mídia protegida e fontes que dependem de resolução especial ficam fora do escopo. Formato e comprimento válidos não garantem decodificação ou integridade de cada quadro.
- Uma gravação por vez. A TV precisa comportar o arquivo e manter uma reserva de 1 GiB, exibida como 1 GB. A gravação usa blocos de 128 KiB com nova verificação de espaço a cada 8 MiB. O progresso visual é limitado a aproximadamente uma atualização a cada 300 ms.
- O aplicativo usa a pasta privada fora do backup, separada por perfil e vínculo da conta. Registra título, tamanho, extensão e posição local. Não grava o endereço de origem nem os cabeçalhos da solicitação como metadados. Limpar dados, excluir o perfil ou desinstalar pode apagar os downloads.
- O vídeo só aparece após gravação, sincronização, conferência de comprimento e troca do nome da pasta provisória. Uma interrupção abrupta do processo pode deixar resíduos temporários, limpos ao reabrir a lista ou iniciar uma gravação no mesmo escopo.

## Investigação e correções

| Situação observada ou reproduzida | Decisão na C52 | Evidência focada |
|---|---|---|
| Troca de rota durante resolução de nomes | O DNS da Cloudflare compartilha uma janela limitada de reconexão de 1 s. Endereços IP e localhost continuam locais. Se o Android omitir o aviso de volta, a consulta pede nova leitura do estado local no máximo uma vez por segundo durante a lacuna. | 5 falhas em 7 casos iniciais na base. 9 de 9 aprovados na C52, incluindo falha de registro e aviso ausente. |
| Todos os caminhos DNS temporariamente em espera | Preserva entradas saudáveis do cache. O modo Android continua independente e o modo Cloudflare não troca de resolvedor silenciosamente. | Testes de cache e das famílias IPv4 e IPv6 incluídos acima. |
| Reprodução parada por falta de rede sem novo aviso do Android | Durante a espera, verifica localmente a conexão a cada 2 s. Rede validada pode liberar a recuperação antes disso. Mantém a tolerância de 10 s para uma rota ainda sem validação. Uma pausa explícita cancela a espera. | Nos mesmos 8 cenários, 3 aprovados na C51 e 8 na C52. A bateria local ampliada aprovou 46 testes. |
| Leitura paralela opcional repetia a abertura do mesmo trecho | Reutiliza o prefixo já lido. Verifica limites, posição, tamanho conhecido, endereço final e validadores disponíveis. Impede laços de leitura sem progresso e evita transformar um Retry-After muito alto em repetição imediata. | Em uma bateria de 27 casos da base houve 8 falhas. A revisão final aprovou 28 de 28, incluindo 9 novos. |
| Retorno tardio de dados do TMDB após troca de perfil | A consulta alternativa confere o perfil antes e depois do enriquecimento e antes de mostrar erro. | Inspeção do fluxo e regressão geral. A corrida entre perfis ainda merece teste na TV. |

No arquivo sintético de 470.071 bytes, a leitura inicial pedia `0–262143` e depois `0–470070`. A C52 pede `0–262143` e `262144–470070`. Isso evita 262.144 bytes duplicados, cerca de 35,8% do volume solicitado **nesse ensaio**. O teste com servidor que anuncia intervalos mas os ignora passou de três para duas solicitações. O recurso paralelo permanece opcional. Esses números não medem o ganho de velocidade na internet ou numa transmissão HLS.

## Validação

[Compilação e JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52871315164) · [Laboratório Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52871318712) · [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52875786069) · [Anexo da publicação](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52875912245)

| Verificação | Resultado |
|---|---|
| JVM FullDebug | 4.453 aprovados, ante 4.419 na C51 |
| JVM FullRelease, seleção do projeto | 1.084 aprovados, ante 1.050 na C51 |
| Casos novos em cada variante | 34, distribuídos em 9 de DNS, 8 de recuperação, 9 de leitura por intervalos e 8 de downloads |
| Suíte Android principal | 110 aprovados, incluindo os 109 anteriores e reprodução de arquivo local até o primeiro quadro |
| Seletor e navegação adicionais | 48 execuções do seletor e 8 de navegação. Conferidos formato e dimensões de 168 capturas, sem avaliação visual automática de fluidez |
| Migração C51 → C52 | 6 combinações de política HTTP e DNS com atualização, reabertura e reinicialização no emulador. Sem incidente de encerramento registrado |

Comparação feita por casos dos relatórios de testes, mantendo os aprovados da C51. O teste Debug dependente de URL externa continuou ignorado. As baterias parciais e os ensaios adicionais têm sobreposição e não devem ser somados como casos exclusivos.

A [primeira rodada JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52798925557) revelou duas falhas na simulação de exclusão de perfil. O objeto de contexto simulado não entregava uma pasta válida para os arquivos sem backup. A correção fornece um diretório de teste e exige também a remoção dos arquivos completos e parciais do perfil excluído, mantendo os de outro perfil. Os três testes locais de remoção e a [nova bateria JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52801632107) passaram.

O [primeiro ensaio Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52798931714) expirou aguardando o primeiro quadro do vídeo local. O gesto de toque foi substituído no teste pelo comando OK do controle remoto sobre o botão com foco. A nova verificação exige que a lista dê lugar ao player e que o player confirme a renderização do primeiro quadro em até 30 s. Esse prazo é um limite de teste, não uma medição do tempo de abertura.

No [segundo ensaio Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52866359116), o comando OK abriu o vídeo e revelou uma exceção real em `PlayerView.setShowSubtitleButton`. O layout de streaming do projeto omite o controlador padrão do Media3 porque usa controles próprios. O player local passou a ter um [layout independente](https://github.com/maurotrindade77/NuvioTV-Plus-/compare/0768f49011da1579f1b28d9410c988d1d89efd63...f4d9d8e673118df84651d72b20eb225d7a27dad1) com superfície de vídeo, legendas, indicador de espera e controle Media3. O layout de streaming permaneceu intacto. A compilação final e o laboratório Android foram repetidos na mesma revisão `f4d9d8e673118df84651d72b20eb225d7a27dad1`, mantendo o teste pelo controle remoto e a confirmação efetiva do primeiro quadro.

### Reprodução e retomada

Valores em milissegundos. O alvo da busca no vídeo sintético é 142.138 ms. As colunas finais são posições na linha do tempo. O tempo de retomada vem do marcador `playMs` do ensaio. Cada execução é uma amostra. Não há base para converter diferenças pequenas em promessa de desempenho.

| Execução | Cenário | Respostas 502 | Retomada | Posição salva | Posição reaberta |
|---|---|---:|---:|---:|---:|
| C51 · comparativo | Busca direta | 0 | 1.401 | 142.383 | 143.590 |
| C51 · comparativo | HTTP 502 transitório | 1 | 1.624 | 142.198 | 143.638 |
| C52 · comparativo | Busca direta | 0 | 1.432 | 142.409 | 143.525 |
| C52 · comparativo | HTTP 502 transitório | 1 | 1.651 | 142.204 | 143.625 |
| C52 · suíte | HTTP 502 persistente | 6 | 24.016 | 142.000 | 143.277 |
| C52 · suíte | Busca direta | 0 | 1.458 | 142.319 | 143.668 |
| C52 · suíte | HTTP 502 transitório | 1 | 1.484 | 142.292 | 143.448 |

No caso persistente, o servidor do laboratório força erros antes de permitir a recuperação. O teste verifica a posição pendente na reconstrução e o retorno de áudio e vídeo. Uma fonte definitivamente indisponível ainda pode exigir outra escolha. Os ensaios não garantem continuidade entre sinais ao vivo com linhas do tempo diferentes.

### Leitura comparada no Android

Seis instalações alternadas, três por versão, exercitaram sete casos cada. As respostas válidas, completas e redirecionadas foram aceitas. As respostas com posição errada, bloqueio, intervalo fora do arquivo ou troca de representação foram recusadas. Em outro cenário, o servidor foi deliberadamente limitado a blocos de 64 KiB a cada 125 ms. As 12 leituras devolveram os 4.096 bytes esperados com duas requisições cada.

| Mediana de três leituras após busca | C51 | C52 |
|---|---:|---:|
| Vetor de bytes | 6.108 ms | 6.108 ms |
| Buffer direto | 6.115 ms | 6.118 ms |

A duração inclui a limitação artificial do servidor. Os [dados de leitura](C52/validacao/range.json) são específicos deste teste de reposicionamento. A economia de 256 KiB descrita antes foi medida em outro teste, de leitura contínua a partir do início do arquivo.

### Transferência real em rede local de teste

O cliente da C52 foi exercitado em JVM contra um servidor HTTPS de loopback com confiança restrita ao processo de teste e vídeo MP4 sintético. O arquivo direto e o redirecionado por HTTPS coincidiram byte a byte com o original. Foram rejeitados redirecionamento para HTTP, corpo truncado, tamanho desconhecido, HTTP 206 e HTTP 502. Cancelamento e perda do vínculo ativo também interromperam a gravação. Nenhum dos sete casos deixou pasta parcial no ensaio. A troca de proprietário foi simulada na função de verificação. O teste Android gravou o vídeo de referência, conferiu isolamento, reabertura, primeiro quadro e remoção. Os dois ensaios cobrem partes distintas do fluxo, sem acesso a contas ou serviços VIP.

Os arquivos [Probe.kt](C52/validacao/Probe.kt) e [local.py](C52/validacao/local.py) descrevem o ensaio adicional. Para reproduzir, use um `sample.mp4` sintético, um certificado de teste para 127.0.0.1 e sua chave em `server.crt` e `server.key`, inicie o servidor e execute o Kotlin com as classes internas de teste do aplicativo e um repositório de confiança temporário da JVM. Nenhuma chave integra a documentação ou o APK.

## Preservação, distribuição e limites

- Branch `nuviotv-tv-p755`. Código publicado `f4d9d8e673118df84651d72b20eb225d7a27dad1`. Controle da C51 `80be21c0089ef79baa75b3260cd47c911454ce9d`.
- Pacote `com.nuvioplus.tv.tclp755`, versão interna `1137` após `1136`, ARM de 32 bits. APK de 72.925.793 bytes.
- SHA-256 do APK `213abccef0238c7950d1b4195375350dfbf53a7fe5c610c1585b3f1717824f8a`.
- Certificado SHA-256 `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d`, idêntico ao da C51. Assinaturas v2 e v3 verificadas. Conferidos alinhamento, revisão incorporada e igualdade binária entre o arquivo público e o assinado.
- As 10 permissões e as 28 bibliotecas nativas coincidem com as da C51. Permanecem os ajustes do player de streaming, buffer personalizado de 15/45/5/3 s, histórico de 0 s, configuração de memória, escolha de DNS, recuperação prioritária da mesma fonte e proteções dos add-ons.
- Continuam valendo as melhorias da C51 na tela inicial, na Biblioteca, no seletor e na TV ao vivo. Não se alterou a política de troca temporal de fontes ou de sincronização da nuvem.

## Verificação sugerida na TCL

1. Instale por cima da C51. Confira perfis, Biblioteca, Continuar assistindo, DNS e configurações do player.
2. Experimente um episódio com áudio e legendas e um filme em 4K. Durante uma queda breve, verifique a posição de retomada. Em outra tentativa, pause e confirme que a reprodução respeitou a pausa.
3. Baixe um arquivo pequeno autorizado mantendo a janela aberta. Abra em Downloads, confira áudio, avanço, saída e retomada. Verifique o isolamento com outro perfil e remova pelo perfil original.
4. Confira um canal ao vivo, os Favoritos e Esportes do dia. Se surgir um problema, anote horário, fonte e etapa e guarde somente o diagnóstico necessário, sem tokens ou links assinados.
