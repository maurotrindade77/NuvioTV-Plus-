# TCL P755 · C54A · Downloads

[Baixar o APK assinado](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-54a/NuvioTV-Plus-TCL-P755-Candidato-54A.apk) · [Pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-54a) · [Comparar com a C54](https://github.com/maurotrindade77/NuvioTV-Plus-/compare/tcl-p755-candidato-54...tcl-p755-candidato-54a)

A C54 já estava publicada em `e42a42419c8b2fc77e80ac632ba3d690e9a0b3f8`, código 1139. A C54A preserva aquele APK e sua tag, incluindo as correções da atualização da biblioteca após erro e da sincronização do teste de perfil. A ampliação dos downloads está nos commits `a30c1fddc` e `b3e2fb76c` da branch `nuviotv-tv-p755`.

## Como usar

1. Instale sobre a C54 ou C53 desta edição, sem limpar os dados. Na seleção manual de fontes, escolha **Baixar**, a fonte e **Iniciar download**.
2. Se a fonte solicitar HTTP e o modo estiver em **Perguntar**, confira o aviso e escolha **Permitir HTTP e baixar** se confiar na fonte. HTTP trafega sem criptografia. O bloqueio e a autorização permanente dos ajustes continuam valendo, inclusive nos redirecionamentos.
3. Mantenha a janela aberta até o fim. Sair da tela cancela e descarta a cópia parcial. O aplicativo reserva 1 GiB livre. Com tamanho desconhecido, a tela mostra o volume recebido sem inventar porcentagem ou prazo.
4. Abra **Biblioteca → Downloads** com o mesmo perfil para assistir, retomar ou remover o conteúdo.

## Alcance e limites

| Entrada | Tratamento |
|---|---|
| Arquivo direto HTTP ou HTTPS | Aceita endereços opacos, sem extensão ou tamanho, e respostas parciais coerentes. O extrator do Media3 verifica amostras de áudio ou vídeo. Não é uma decodificação integral. |
| Continuação | Exige consistência de faixa e identificação forte do arquivo. Pausa e retomada dependem da resposta do servidor. Um arquivo trocado ou uma faixa incompatível invalida a cópia. |
| HLS finalizado | Playlist simples ou variante com maior bitrate declarado e faixas associadas compatíveis. Salva segmentos e reescreve as referências para o armazenamento local. |
| DASH estático | Índice finito de segmentos. Escolhe por bitrate dentro de cada grupo e reconstrói um MPD local. Algumas organizações de índice ou linha de tempo ainda são incompatíveis. |
| Add-ons e debrid | Tipos personalizados de catálogo podem apresentar a opção de download. A resolução elegível usa o provedor configurado após confirmação. O provedor precisa entregar uma mídia acessível. |
| Fora da cobertura | Gravação de canal em andamento, HLS criptografado, DRM, magnet ou torrent bruto, NZB e identificadores externos sem mídia direta. O download de pacotes HLS e DASH requer a janela aberta e não oferece pausa por segmento. |

A referência do [Nuvio Plus Mobile](https://github.com/maurotrindade77/Nuvio-PlusMobile/tree/5db7e6e944671ef2675d652fc719025fc738bd90) orientou a remoção dos filtros por esquema, nome e tamanho. O Mobile não foi alterado. A edição TV continua usando a configuração DNS do aplicativo, validação TLS, isolamento de credenciais entre origens e armazenamento privado por perfil. Os índices locais usam nomes gerados. O caminho de reprodução online e os ajustes de buffer permanecem os da C54.

## Evidências

- **Ambiente local**. Na verificação de 39 testes, dois casos novos falharam antes das correções e os 39 passaram depois. Um servidor podia responder com texto de erro e status 200 em um segmento. Agora a cópia verifica os bytes iniciais de formatos conhecidos e remove o pacote recusado. Um redirecionamento entre origens podia descartar o `If-Range` ao continuar no destino já verificado. A retomada agora preserva o validador nesse destino e restringe os cabeçalhos privados.
- A primeira execução do Gradle atravessou a edição dos arquivos e também registrou as duas falhas. Repetida com o código consolidado, a seleção FullDebug passou em 66 testes. Os 39 testes se sobrepõem à seleção maior.
- **Transferências locais**. 21 cenários com 29 requisições GET em servidores HTTP e HTTPS de teste. Comparação binária com mídia sintética, respostas truncadas, cancelamento, autorização, redirecionamento e integridade de faixas. Essa verificação injeta comparação de bytes. A validação do Media3 pertence à suíte Android.
- **GitHub Actions**. A compilação preliminar 53175987998 foi substituída pela revisão corrigida e o laboratório 53175972124 foi cancelado para liberar os executores. Os números abaixo são da revisão publicada.

| Validação | Resultado |
|---|---|
| [FullDebug JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/53177078251) | 4520 aprovados, 1 ignorado por depender de entrada externa. FrameRateUtilsAfrTest.live test real extensionless debrid MP4 URL detects frame rate |
| [FullRelease JVM, seleção do projeto](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/53177078251) | 1151 aprovados, 0 ignorados |
| Regressão JVM | 20 novos testes por variante. Comparação nominal com a C54. Um teste antigo de restrição a HTTPS foi substituído para cobrir os dois esquemas. |
| [Android TV emulado, FullDebug API 36 x86_64](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/53177062969) | 121 testes principais, incluindo 8 de mídia. Os testes de primeiro quadro desligam o servidor antes de abrir a cópia local. |
| Complementos Android | 48 testes do seletor, 8 de navegação, 12 leituras de faixa, 7 casos VOD. As comparações incluem controle C54. |
| Migração de teste C54 → C54A | 6 combinações entre modos de HTTP e DNS, com reabertura e reinicialização. O ensaio usou o pacote de teste. |

O workflow conferiu as configurações públicas de login e TMDB no APK de produção. A verificação de login compara o cliente com a referência do NuvioTV. A autenticação de uma conta real na TCL fica para o teste físico.

## Identidade da distribuição

[Compilação](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/53177078251) · [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/53182495815) · [Anexo à pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/53182625129)

- Revisão e tag de compilação `b3e2fb76cd5662d1f36f088ed7927a6461b13a9f` · `tcl-p755-candidato-54a`
- FullRelease `1.2.0-beta.4-tcl-c54a` · código 1140 · `com.nuvioplus.tv.tclp755` · exclusivamente `armeabi-v7a`
- APK avulso com 72946273 bytes e SHA-256 `60df7a5672776b1b0b7ece649441f5cbc6818f1a9e7ab6ef5fbd88b4d9aa7643`
- Certificado SHA-256 `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d`, igual ao da C53 e da C54. Assinaturas v2 e v3 e alinhamento verificados.
- 28 bibliotecas nativas idênticas à C54 e 10 declarações de permissão preservadas. Comparação de 1102 entradas entre a compilação e o pacote assinado. Download público idêntico ao assinado.

[Recibo](C54A/validacao/public.json) · [Resultados do GitHub](C54A/validacao/resultados.json) · [Testes locais](C54A/validacao/local.json) · [Cenários HTTP e HTTPS](C54A/validacao/https-local.txt)

## Validação na TCL

A instalação física, as fontes reais do usuário e a compatibilidade de cada codec com a TV continuam pendentes. Confira os perfis e arquivos anteriores após atualizar. Teste uma fonte HTTP e outra HTTPS, de preferência uma sem extensão, um filme ou episódio do provedor configurado e gravações HLS e DASH quando disponíveis. Após salvar, desligue a rede, abra a cópia local, avance, retome e confira imagem, áudio e legendas. Verifique o cancelamento e a ausência de arquivos incompletos. Em caso de erro, registre o tipo da fonte e a mensagem exibida, sem expor os endereços ou tokens.
