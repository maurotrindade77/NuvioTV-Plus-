# Decisão pendente sobre TLS e headers de mídia

Estado de ensaio. O aplicativo entregue ainda aplica a política da revisão base. A07 muda a vida das tentativas. O proprietário ainda precisa decidir quais origens concretas terão autorização para certificados particulares e quais origens de CDN poderão receber cada header sensível.

Na proposta, o cliente primário valida cadeia e hostname. Para um servidor particular cadastrado, a confiança deveria vincular origem HTTPS exata e certificado/CA escolhido. Um IP de LAN por si só não autoriza exceção. Serviços primários e DoH seguem estritos. Um add-on com certificado inválido hoje aceito passaria a falhar até a autorização explícita. Uma CDN autorizada apenas a transportar o vídeo pode receber Range e headers de mídia compatíveis, mas o acesso a Authorization, Cookie e headers privados do provedor depende de delegação expressa por origem e por nome de header. Reavaliar a cada redirect **e** a cada URI de manifest, playlist, áudio, legenda e segmento. Bloquear downgrade de uma sessão HTTPS autenticada. O cadastro de uma origem HTTP explícita requer decisão própria. Falha de certificado não autoriza fallback para outra política de DNS.

Pontos de integração para revisão posterior incluem o cliente de add-ons em NetworkModule, PlayerPlaybackNetworking, OkHttpDataSource, a fábrica de fontes e os proxies de legenda. Aplicar também ao cookie jar, comparar esquema, hostname canônico e porta efetiva após normalização no HttpUrl do OkHttp e preservar o Range gerado em cada DataSpec. Uma extensão que abra seu próprio socket continua fora dessa garantia.

A fixture abaixo é um modelo de decisão executável, com origens sintéticas. A implementação futura deverá repetir a matriz com MockWebServer, certificados de teste, metadados/playlist com CDN e cabeçalhos observados no servidor de destino.

```sh
python3 docs/optimization/propostas/trust/origens_test.py
```
