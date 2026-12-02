# DNS Cloudflare no Android

Em **Ajustes → Rede**, o controle **DNS Cloudflare** fica desligado em uma instalação nova. A escolha é salva no aparelho e é lida uma vez ao iniciar o processo. Se a linha indicar uma alteração pendente, force a parada do NuvioTV nas configurações do Android e abra o app novamente.

**Testar DNS Cloudflare** consulta A e AAAA de `example.com` em paralelo pelos mesmos clientes DoH usados pelo app. No modo padrão, essas consultas só são feitas ao abrir ou repetir o diagnóstico. Cada família ignora o cache e o cooldown do tráfego normal. O painel mostra o número da tentativa, o tempo total medido pelo relógio monotônico e a duração de cada família, incluindo as tentativas de rota que ela precisou fazer. O total mede o intervalo real da tentativa. Por família, o painel diferencia endereços recebidos, resposta válida sem endereços, tempo esgotado e ausência de resposta válida. O IP aparece quando houve resposta DNS válida, com o rótulo **rota alternativa** para as rotas posteriores à principal.

| Respostas das duas famílias | Resumo |
|---|---|
| Ambas com endereços | Funcionando |
| Ambas válidas e sem endereços | Sem endereços |
| Ambas sem resposta válida, inclusive timeout | Sem resposta |
| Demais combinações | Resultado parcial |

Para verificar a reprodução, abra um vídeo.

## Alcance

- O resolvedor usa DNS sobre HTTPS binário em `https://cloudflare-dns.com/dns-query`. A ordem de conexão é `1.1.1.1`, `1.0.0.1`, `2606:4700:4700::1111` e `2606:4700:4700::1001`. O cliente dedicado conecta a um IP conhecido, com SNI, verificação de hostname e validação da cadeia TLS do Android para `cloudflare-dns.com`.
- No modo Cloudflare, os clientes integrados conectam diretamente para que o próprio app resolva o destino. Esse modo não recorre ao DNS padrão quando o DoH falha. IPs literais e nomes `localhost` continuam funcionando sem uma consulta Cloudflare. Nomes que só existem no DNS da rede local podem exigir um IP literal ou o modo padrão.
- Os clientes OkHttp de add-ons, o backend HTTP/WebSocket do Supabase, a carga de imagens e os clientes HTTP do app que já priorizavam IPv4 usam o resolvedor selecionado. Essa ordenação também vale no modo Cloudflare.
- A reprodução Media3 herda a seleção nos clientes HTTP, incluindo a alternativa de TLS para mídias locais, a tentativa HTTP/2, o caminho paralelo de Range, as leituras de capítulos MKV, playlists e segmentos HLS e DASH, chaves HLS, sondagens e legendas HTTP internas. O modo selecionado também cobre downloads e sondagens de legendas usados pela sincronização. A política de certificados dos servidores de mídia e add-ons permanece a do respectivo cliente, enquanto as consultas DoH sempre usam validação TLS.
- MPV, players externos e protocolos ou serviços que resolvem nomes em componentes próprios seguem o DNS desses componentes. Isso inclui o processo nativo do Usenet, conexões abertas por extensões fora dos clientes do app, o navegador de login e o download do modelo ASR. Quando o Media3 informa uma falha do resolvedor Cloudflare, o app não tenta contorná-la trocando automaticamente para MPV.
- O Android mantém suas próprias configurações de DNS. Uma troca da rede padrão ou de suas propriedades de link invalida o cache DoH e o diagnóstico e cancela as chamadas DoH antigas. Uma resolução interrompida pela invalidação pode ser repetida uma vez no resolvedor da rede substituta, dentro do prazo original. Se o Android comunicar a perda primeiro, a espera pela nova rede usa o menor valor entre 1 segundo e o tempo restante. As conexões de conteúdo têm seu próprio ciclo de vida nos clientes.

## Prazos e cache

Cada resolução tem um prazo absoluto de 8 segundos que inclui fila, tentativas de rota e eventual recuperação. Cada rota recebe até 1 segundo do saldo. A primeira família a entregar endereços dá à outra até 300 ms do saldo restante. Depois disso, o resolvedor devolve os endereços já disponíveis e cancela o `Call` pendente. A resposta vazia de uma família deixa a outra continuar até o prazo. O diagnóstico tem até 8 segundos próprios e aguarda o resultado das duas famílias.

O limite escolhido para TV é de **4 nomes ativos e 24 em espera**, em ordem de chegada. Chamadores do mesmo nome compartilham uma resolução. A espera por vaga usa o menor valor entre 750 ms e o saldo. Os 4 nomes ativos permitem até 8 consultas de família em paralelo, com menos sockets e trabalho simultâneo que o teto de 24 resoluções ativas. A fila absorve picos curtos de catálogo. Fila cheia, espera expirada e execução rejeitada retornam falha transitória sem gravar cache.

Há dois pools por processo, um para A e um para AAAA. Cada um tem até 5 trabalhadores, com 4 para os nomes ativos e margem para o diagnóstico, e uma fila interna de 10 tarefas para transferências curtas e cancelamento entre gerações. Os pools são reaproveitados após troca de rede. Trabalhadores ociosos saem após 30 s. O diagnóstico usa ainda um coordenador com 1 trabalhador e 1 tarefa em espera. A associação entre cada consulta de família e seu `Call` permite cancelar uma consulta sem cancelar tráfego de outros nomes.

O cache guarda até 256 nomes. TTL positivo e CNAME têm teto de 300 s, e TTL negativo com SOA tem teto de 60 s. Endereços de uma única família com a outra indisponível são guardados por até 5 s, respeitando o TTL positivo. Quando uma família devolve endereços e a outra devolve NXDOMAIN, os endereços têm validade de até 5 s. Com zero endereços, NXDOMAIN válido tem o TTL negativo correspondente, duas respostas vazias confirmam ausência de endereços e uma resposta vazia isolada é inconclusiva. Falhas do upstream podem ser guardadas por até 5 s. Falhas HTTP ou de transporte pausam a rota por 15 s apenas na família afetada. Cancelamentos intencionais ficam fora desse cálculo.

## Validação

O workflow **PR Full Debug Build** roda ao publicar `nuviotv-cloudflare-dns`. O PlaystoreDebug é opcional na execução manual. O workflow usa a URL e a chave pública de cliente da distribuição Android oficial e verifica esses valores, a revisão e as ABIs do APK universal antes do upload.

Os testes JVM cobrem respostas DNS binárias, as quatro rotas simuladas, isolamento das famílias, concorrência, prazos, cancelamento OkHttp num servidor local, cache e invalidação por troca de rede. As medições e pendências de validação estão no [relatório](CLOUDFLARE_DNS_VALIDATION.md).

```sh
./gradlew :app:testFullDebugUnitTest --tests '*CloudflareDns*' --tests '*SettingsCatalogTest*'
./gradlew :app:testPlaystoreDebugUnitTest --tests '*CloudflareDns*' --tests '*SettingsCatalogTest*'
./gradlew :app:assembleFullDebug :app:assemblePlaystoreDebug
```

Em Android TV e Google TV, reinicie o processo após mudar o modo. No modo padrão, confirme que o DNS normal continua ativo durante e após o diagnóstico explícito. Com o DoH ligado, abra um catálogo com muitas imagens e add-ons, autentique e abra uma fonte autorizada HLS ou DASH. Verifique playlist, segmentos, legendas externas e sondagens. Pelo D-pad, verifique leitura dos quatro estados e das rotas alternativas, rolagem, **Testar novamente**, **Fechar** e retorno ao item de origem. Repita com fonte e tamanho de texto maiores. Compare o uso de memória, CPU, threads e conexões com o catálogo em carga e após várias trocas de rede. Nas variantes com interface por toque, repita a navegação por toque.

### Rotas alternativas e troca de rede na TV

1. Abra **Ajustes → Rede → Testar DNS Cloudflare**. Registre o IP que respondeu a A e AAAA. Uma resposta AAAA por `1.1.1.1` indica que a consulta de registros IPv6 funcionou por transporte IPv4.
2. Em uma rede de teste, bloqueie temporariamente TCP/443 da TV para `1.1.1.1`. Force a parada do app e abra-o novamente para iniciar novas conexões. Rode o diagnóstico, confirme `1.0.0.1` nas respostas e abra uma fonte HLS ou DASH com o modo Cloudflare ativo.
3. Em uma rede com conectividade IPv6, bloqueie também `1.0.0.1` e repita. Confirme `2606:4700:4700::1111` no painel e o destino IPv6 nas conexões da TV. Bloqueie esse IP para testar `2606:4700:4700::1001`.
4. Bloqueie as quatro rotas. O painel deve indicar **Sem resposta** em até oito segundos, e um hostname inédito deve falhar no modo Cloudflare sem uma consulta ao DNS do sistema. Remova os bloqueios e reinicie o processo para limpar cache e conexões.
5. Mude entre Wi-Fi e Ethernet com o painel aberto. Confirme que o resultado anterior desaparece e que **Testar novamente** consulta pela rede atual. Repita ao abrir uma fonte com hostname inédito. Registre a recuperação da resolução e o comportamento observado no player.

## Atribuição

O resolvedor e o diagnóstico foram adaptados do **Nuvio Native Legacy**, de **Mauro Trindade**, sob GPL-3.0. A referência é a revisão [8425838a2 e seus arquivos de DNS](https://github.com/maurotrindade77/nuvio-plus/tree/8425838a2331fac9e5008087f24946d2f23cd23e/docs/features/dns-cloudflare). A decodificação DNS usa dnsjava 3.6.3 sob licença BSD de três cláusulas.
