# A08 · decisão sobre certificados e headers de mídia

O FullRelease técnico preserva a política em uso no 01B. A proposta fica em referência separada para revisão. Sua aprovação exige um novo build e novo hash de candidato.

| Fluxo | Política atual | Política proposta e efeito |
|---|---|---|
| Add-ons e cache de legendas | Cliente separado aceita certificados e nomes fora da validação padrão. | Validar cadeia e hostname. Usar cache novo para que respostas do cache permissivo anterior não atravessem a mudança. Certificados próprios sem cadeia aprovada deixam de funcionar. |
| Media3, sondas, áudio, playlists e segmentos | O cliente principal valida TLS, com repetição permissiva em exceção TLS. Headers de várias fontes são reaplicados em redirects. | Validar TLS sem repetição permissiva. Identificar a origem inicial por esquema, hostname canônico e porta efetiva. Redirecionamentos e URIs de segmentos são avaliados independentemente; credenciais e headers do provedor permanecem na origem inicial. A CDN recebe `Range` do DataSource e os headers de negociação `Accept`, `Accept-Language` e `User-Agent`. |
| Legendas com headers próprios | A política de headers compara principalmente hostname. Há uma repetição de TLS permissiva. | Ter escopos exatos e separados para stream e legenda. Usar cliente validado sem repetição permissiva. Um destino com mesmo hostname e outra porta fica fora do escopo. |
| Range paralelo e extensão CloudStream | Os cookies compartilhados são guardados por hostname. | Guardar por esquema, hostname e porta; conferir validade, caminho e escopo do cookie. A fábrica Range só lê/grava cookies da origem de reprodução. O cliente gerenciado da extensão não carrega os cookies da origem inicial em outro destino. |
| Pontes Native Fetch e plugins | A ponte gerenciada permite redirects entre esquemas e encaminhamento automático de headers. | Aplicar validação de origem a cada redirect gerenciado e preservar a opção de não seguir redirects. Plugins que implementam pilha própria exigem avaliação separada. |
| MPV/FFmpeg | `tls-verify=yes` e CA bundle; os headers são configurados globalmente pela engine. | Manter validação e CA bundle. Entregar à engine somente headers de negociação, pois a integração atual não controla delegação por redirect e segmento. Fontes que dependem de autenticação por header no MPV podem falhar e precisam de ensaio específico. |
| DoH e APIs de primeira parte | Cloudflare usa hostname e cadeia validados. APIs fixas usam cliente validado. | Preservar a política existente, bem como cache, prazos e cobertura DNS. A07 permanece responsável por deadline e cancelamento da repetição HTTP/2. |

Os testes da proposta usam dois servidores locais em portas distintas com credenciais sintéticas. Exercitam TLS real com certificado desconhecido e hostname incorreto, mesma origem, outra origem, mudança de porta, HTTPS→HTTP, `Cookie`, `Range` e um endereço de segmento em manifesto sintético. Eles não exercitam o demuxer do MPV, ALPN real do servidor do provedor ou o decoder da TCL. Usenet, outros sidecars e players externos podem usar pilhas próprias; usar o hostname ou um IP particular não habilita confiança nesses caminhos.

Os clientes gerenciados da proposta interrompem redirecionamentos que mudam de esquema. Uma fonte que começa em HTTP e redireciona para HTTPS pode precisar cadastrar diretamente a URL HTTPS. Somente uma origem HTTPS com cadeia válida entra como exceção futura, por autorização específica.

## Escolha para o próximo candidato

- **Adotar validação estrita.** Aplicar o patch e repetir os testes no APK minificado. Na TV, conferir add-ons usados no dia a dia, legendas externas, troca de áudio, HLS e Range. Fontes que dependam de certificado próprio ou entreguem segmentos a uma CDN que exige headers privados podem precisar de configuração. Para examinar uma exceção, informe esquema, hostname, porta e os nomes dos headers necessários, sem valores de credenciais. Autorizar um certificado/CA para uma origem e autorizar um header para outra origem são decisões independentes.
- **Manter a compatibilidade atual.** Registrar explicitamente as fontes e o motivo. O risco residual inclui aceitação de certificados inválidos pelo cliente permissivo e encaminhamento de headers a origens diferentes. Essa escolha preserva o comportamento em uso e deixa o risco identificado.

Sem uma necessidade concreta, a proposta habilita zero exceções. Uma exceção futura deve limitar a confiança a certificado/CA e origem HTTPS exatos, com hostname validado. Uma CDN autorizada recebe somente os headers necessários por nome e destino. Certificado inválido e troca de rede não autorizam resolver DNS pelo sistema quando o DoH está ligado.
