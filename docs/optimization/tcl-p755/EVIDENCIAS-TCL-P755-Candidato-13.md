# NuvioTV Plus TCL P755 · Candidato 13

O C13 parte do C12 público, revisão `de001fae42d11f50e496ab3fbe81eca4f7315ba6`, e da documentação na revisão `cc465d7a4512b2ceb3d3599b518273cdd9eaa2d7`. O destino é `nuviotv-tv-p755`. A entrega prevista é um único FullRelease `armeabi-v7a`, pacote `com.nuvioplus.tv.tclp755`, versão `1.2.0-beta.4-tcl-c13` e `versionCode` 1098. O assinador exige o certificado do C12, SHA-256 `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d`. [Release do C12](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-12)

A revisão do aplicativo testado localmente e no emulador é `a5a5c85985d0a5daa265aab1ac6d72152024ff8e`. A compilação do GitHub usa `02aed96dd120abb101aedd55c41ab3680faea2de`, que acrescenta a aceitação explícita de ARM32 no verificador do backend público. [Revisão de compilação](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/02aed96dd120abb101aedd55c41ab3680faea2de) · [GitHub Actions](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48667840223)

## Diagnóstico e continuidade

- **Diagnóstico de tentativas de reprodução** em **Configurações → Reprodução**. Histórico em memória por perfil, limitado a três tentativas e 40 eventos por tentativa, com 15 minutos de validade após o fim. O primeiro quadro, a primeira resposta HTTP e a falha terminal têm espaço reservado. Os dados são categorias, tempos e códigos numéricos. A tentativa termina ao trocar ou liberar a abertura de mídia, no fim natural ou após uma falha terminal.
- **Media3**. As fábricas existentes conectam cada chamada OkHttp à tentativa que estava aberta ao criar a chamada. O fallback HTTP/2 herda o vínculo da chamada pai. Manifestos, segmentos, sondagens e leituras paralelas passam pelas fábricas já usadas pelo player. Os callbacks registram DNS, conexão, TLS e cabeçalhos de rede disponíveis. A primeira resposta pode ser um redirecionamento ou uma falha. Um cache atendido localmente, uma conexão reutilizada ou uma origem HTTP podem omitir etapas. DRM, RTSP e transportes nativos têm cobertura própria e podem deixar marcos indisponíveis.
- **libmpv**. O histórico recebe abertura, posição observada, fim de arquivo e código nativo de erro quando disponíveis. A abertura do arquivo e a posição vêm do motor. A rede nativa, o primeiro quadro e a saída de áudio permanecem **Não observado**.
- **Diagnóstico da reprodução ao vivo**. Conserva a última sessão local do Media3 por perfil. Recarga da lista, confirmação com OK, reabertura e saída são eventos distintos, com amostras recentes reservadas ao redor dos incidentes. O relógio do áudio registra início ou retomada. Contadores de vídeo, estado do motor, trilha selecionada e underrun descrevem o player; imagem e som na saída dependem da observação física.
- O código do diagnóstico consome eventos existentes, não abre mídia e não dispara buscas, sondagens ou recuperação. A ocorrência anterior no SporTV permanece sem causa confirmada. As pausas com indicador do Telecine Pipoca são um cenário separado.

## Comparações com as referências

| Referência | Decisão na TV |
| --- | --- |
| BestCine `ed97565e` | A sondagem de HLS opaco e as salvaguardas de origem já estavam no C12. Uma lista IPTV M3U genérica era confundida com HLS. Para conteúdo sem indicação confiável de tipo, o C13 procura uma diretiva `#EXT-X-` no prefixo de até 512 bytes. A normalização do HLS já identificado, `AppDns` e o transporte existente foram preservados. |
| Mobile `bd6e5ddf` | Usei os marcos do histórico móvel como referência. Na TV o registro pertence à tentativa, vincula chamadas de mídia e mantém a entrada terminal e o primeiro quadro sob pressão de eventos. |
| Mobile #2863 | Preservei o mapeamento das legendas do stream, seus rótulos e headers por faixa. |
| Mobile #2925 | A busca por metadata do C12 podia retornar uma série sem episódios. O C13 pode completar apenas a lista usando outra resposta da mesma série. Os metadados preferidos, a ordem do add-on e os indicadores de disponibilidade são preservados. Séries completas mantêm a saída antecipada. |
| Mobile #2915 | O C13 compara o nome sem extensão de vídeo após os matches estritos. Requer um único resultado, respeita pasta indicada e o episódio quando identificável. |
| Mobile #2813, #2876 e #2928 | A política TLS, o watchdog do libmpv e o User-Agent ficam na implementação da TV. Em JVM, a troca de perfil cancelou a busca antiga de fontes antes de aceitar as novas. O gatilho de pré-carga existente antecipa o cartão com um intervalo calculado entre 10 e 30 s. Os testes da política de pós-créditos passaram. A captura de requisições da pré-carga em uma TV permanece pendente. |

[BestCine v1.1.25](https://github.com/BestCine/BestCine/releases/tag/v1.1.25) · [Histórico Mobile](https://github.com/maurotrindade77/Nuvio-PlusMobile/blob/bd6e5ddf53315fb89a141c38dd56d2707a59d94e/composeApp/src/androidMain/kotlin/com/nuvio/app/features/player/PlaybackAttemptTrace.kt) · [Mobile oficial](https://github.com/NuvioMedia/NuvioMobile/commit/f4ac9664dbcd9402ef36f10030d2d74e0831918e)

## Evidência dos controles

| Ambiente | Resultado |
| --- | --- |
| C12 em checkout isolado | 51 casos JVM com os testes novos de metadados e debrid. Houve sete falhas esperadas, seis do debrid nas três integrações e uma da série sem episódios. A prova separada de M3U também falhou na revisão C12, confirmando a classificação indevida. |
| C13 local, teste dirigido | 107 casos FullDebug aprovados. Inclui os controles de HLS/DASH, transporte e redirect, os marcos de TLS e do fallback HTTP/2, resposta de cache, descarte de callback tardio, expiração, limites e isolamento por perfil. |
| C13 local, suites de entrega | FullDebug com 3.919 aprovações, um ignorado e zero falhas. Seleção FullRelease com 445 aprovações e zero falhas. O teste ignorado no FullDebug depende de URL debrid real para medição de taxa de quadros. |
| C13 local, controles adicionais | 43 casos aprovados na seleção de metadados, trace ao vivo, troca de perfil e pós-créditos. Séries completas não consultaram add-on extra. Séries sem episódios ou com resposta de outro ID mantiveram os metadados preferidos. Cancelar um consumidor preservou a busca compartilhada. A idade de um evento do relógio de áudio permaneceu uma observação, sem indicar silêncio nem disparar recuperação. |
| C13 local, APK técnico | Um FullRelease minificado sem assinatura, 72.244.046 bytes, SHA-256 `515a362597ab35ce4aeeff0f8d81b2820cd219f295f079913bee9d85cedb4e22`. O ZIP interno contém 28 binários ELF32 ARM exclusivamente em `lib/armeabi-v7a/`. Pacote, versão, revisão embutida, ausência da permissão do atualizador, membros refletidos do MatroskaExtractor, login público e quatro consultas TMDB passaram. A configuração local não contém os dois endereços públicos de avaliações de episódios. O workflow prepara esses endereços a partir do APK oficial e os verifica na entrega. |
| Verificador de ABI local | Aceitou o APK técnico ARM32 do C13 e rejeitou o universal usado como controle. |
| GitHub Actions, compilação final | FullDebug com 3.919 aprovações, um ignorado e zero falhas. Seleção FullRelease com 374 aprovações e zero falhas. A compilação minificada, a verificação de login, avaliações públicas, TMDB, ABI, membros refletidos e ausência do atualizador passaram. [Execução 48667840223](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48667840223) |
| GitHub Actions, artefato baixado e conferido | Um APK sem assinatura, 72.242.070 bytes, SHA-256 `5816d7ff80e0f07b1aa80ad17bd476a602f0834c2fb0ece7a638932ae6255b4a`. A revisão embutida é `02aed96dd120abb101aedd55c41ab3680faea2de`. Confirmei pacote, código 1098, a única ABI `armeabi-v7a`, as 28 bibliotecas ELF32 ARM, login e avaliações públicas, ausência da permissão de atualização interna e os membros de Matroska usados por reflexão. |
| Android TV no GitHub Actions | 17 testes aprovados no emulador API 36. Cobriu D-pad no novo diagnóstico, atraso de 6 s com retomada na mesma reprodução e zero renovações, filtros, confirmação de episódio e escopo de legendas. O sistema anunciou `x86_64,arm64-v8a`, portanto essa rodada FullDebug não executou o APK ARM32. [Execução e artefatos](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48665311566) |
| TCL P755 e Multilaser TL042 | Instalação, reprodução e saída audiovisual físicas estão pendentes. |

Exemplo de abertura sanitizada no teste JVM de retenção. A tentativa recebe HTTP 307 em `0 ms`, HTTP 200 e primeiro quadro simulado em `30 ms`. Depois de dezenas de eventos, os marcos iniciais continuam na leitura. No teste com servidor controlado, o cliente realmente seguiu `307 → 200`. A confirmação de quadro nesse teste permanece simulada.

Exemplo de falha antes do quadro no cliente controlado. Após o encerramento da tentativa antiga, uma chamada antiga recebeu HTTP 404 e ficou fora da tentativa nova. A tentativa nova recebeu HTTP 503 na conexão reutilizada. O teste fechou o registro com código numérico 2004 simulado. A tela deve mostrar **Não observado** para o primeiro quadro e para a conexão nova.

## Publicação protegida

O assinador do C12 aceita APK universal. O assinador ARM32 fica na revisão `f743d3c7edfecdf53a0faee33d4232cdd5189532` e usa as mesmas credenciais de `tcl-p755-signing`. O verificador confere que as bibliotecas empacotadas são ELF32 ARM, exige os motores nativos da edição, confirma o certificado original do C12 e só aceita um APK assinado no artefato protegido.

O GitHub devolveu HTTP 403 à integração quando tentei adicionar a nova tag ao ruleset. Na conferência após a compilação bem-sucedida, a proteção ainda permitia apenas o assinador `tcl-signing-v2`. O APK C13 está pronto para assinatura e ainda não há uma release C13. O proprietário pode incluir `tcl-signing-v3` na regra **Proteger tag de assinatura TCL**, manter a proteção das tags anteriores e selecionar apenas `tcl-signing-v3` no ambiente `tcl-p755-signing`. Os Secrets atuais e o bypass administrativo desativado permanecem. [Regras do fork](https://github.com/maurotrindade77/NuvioTV-Plus-/settings/rules) · [Ambientes do fork](https://github.com/maurotrindade77/NuvioTV-Plus-/settings/environments)

Após a atualização da proteção, a tag `tcl-signing-v3` deve apontar para `f743d3c7edfecdf53a0faee33d4232cdd5189532` e `tcl-p755-candidato-13` deve apontar para `02aed96dd120abb101aedd55c41ab3680faea2de`. O disparo abaixo deve partir da identidade do proprietário.

```bash
gh workflow run pr-full-debug-build.yml --repo maurotrindade77/NuvioTV-Plus- \
  --ref tcl-signing-v3 -f tcl_signing_mode=publish \
  -f tcl_build_run=48667840223 -f tcl_version_code=1098 \
  -f tcl_candidate_tag=tcl-p755-candidato-13 \
  -f tcl_source_sha=02aed96dd120abb101aedd55c41ab3680faea2de \
  -f tcl_unsigned_sha256=5816d7ff80e0f07b1aa80ad17bd476a602f0834c2fb0ece7a638932ae6255b4a
```

Depois do sucesso do assinador, o workflow de upload recebe o ID da execução protegida e o digest do APK assinado. A release pode ser publicada após o rascunho conter exatamente um APK compatível, com a revisão e o certificado esperados. O hash acima identifica o APK sem assinatura. A conferência do hash final requer o APK distribuído.

A execução preliminar enfrentou HTTP 504 nas transferências de Usenet e Gradle. A versão final do workflow concluiu com sucesso após a adaptação da verificação de backend para ARM32. [Tentativas preliminares](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/48665009742)

## Verificação nas TVs

1. Na TCL P755, instale o APK C13 quando a release assinada estiver disponível. Confira atualização sobre o C12, login e ajustes preservados. Rode na Multilaser TL042 após confirmar `armeabi-v7a` nas ABIs aceitas pelo Android. Uma instalação com o pacote dedicado da Multilaser usa dados próprios.
2. Com buffer padrão, DNS e compatibilidade HTTP habituais, abra um canal e um VOD. Depois do canal, veja os dois diagnósticos em **Configurações → Reprodução**. Depois do VOD, confira a tentativa nova e a última sessão ao vivo preservada. Consulte o histórico da tentativa em até 15 minutos.
3. Na TCL, tente ultrapassar 30 minutos no SporTV/BestCine VIP. Se aparecer tela cinza, registre imagem, som, posição do contador e indicador de carregamento. Se usar **Recarregar**, confirme depois uma fonte com OK e anote se cada ação alterou a saída. Registre separadamente eventuais pausas com carregamento no Telecine Pipoca.
4. Teste a lista inicial, **Trocar fontes** e **Opções de Fontes** de outro episódio pelo controle. Faça o ensaio de seek no Torrentio/TorBox em uma sessão VOD separada. [Roteiro de campo do C12](ROTEIRO-TCL-P755-MULTILASER-C12.md)
