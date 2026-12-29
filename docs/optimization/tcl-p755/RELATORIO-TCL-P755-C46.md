# NuvioTV Plus para TCL P755 — C46

**1.2.0-beta.4-tcl-c46** · código 1131 · Android TV · ARM de 32 bits · branch `nuviotv-tv-p755`

[Baixar o APK](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-46/NuvioTV-Plus-TCL-P755-Candidato-46.apk) · [Publicação](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-46) · [Evidências](C46/validacao/README.md)

O pacote `com.nuvioplus.tv.tclp755` mantém o certificado da C45 e aumenta o código da versão de 1130 para 1131. Instale sobre a C45, sem desinstalar ou limpar os dados. A migração real no painel da TCL P755 ainda precisa ser confirmada.

## Base e integração do material recebido

A tag publicada da C45 aponta para `5e500b72d2dc09b9135b8705de99d70b6ba0fff7`. A integração partiu de `434fab05f8a1a97bf7358d229a8eb3c11ed3d9c7`, preservando a documentação posterior. A revisão da candidata é `91d8d823ab1ed9ff82aaf10fa9abd8ff2929ea10`, árvore `2716bb452fb1180258802fdbb681c4b7d9d880fe`.

O guia de transferência continha dois pacotes e um PDF. A extração e a validação dos inventários cobriram 39 e 97 registros. As cópias externas do patch e do PDF coincidiram com as incorporadas. A aplicação única do patch foi conferida nos 20 arquivos antes da integração das demais mudanças. A bancada externa e os materiais pessoais não integram o APK.

| Entrada | Bytes | SHA-256 |
|---|---:|---|
| Patch de fontes | 145977 | `f9dcc902678705c8ee7e28e3f8a154cd8e1b5706395fa668db4b4c95a3fb3c2f` |
| PDF comparativo | 452535 | `56279cacd081e29eb15fcdff8b233eaf056f9ce13ae0831cbc90e86b59495b8f` |

## O que mudou

**Fontes.** A lista inicial recebe 66% do espaço e a coluna com o contexto recebe 34%. Os painéis durante a reprodução e na escolha de episódio usam os cartões e filtros revisados. O indicador “Assistindo” distingue a fonte em uso do foco do controle. A navegação acompanha a identidade da opção e o último movimento solicitado durante a chegada dos resultados. As verificações incluem teclas rápidas, linhas indisponíveis e abas de provedores pendentes ou com falha. Nomes muito longos ainda podem aparecer abreviados, sobretudo com fonte ampliada.

**DNS.** O teste manual preserva os endereços distintos na ordem da resposta para A e AAAA. Mostra o total, até dois por família e, quando necessário, “Ver todos” e “Ver menos”. A expansão usa o resultado atual. Nenhuma consulta adicional é feita ao expandir. O servidor consultado, a duração e os endereços do domínio aparecem separadamente. Receber vários endereços de destino no teste de nomes não significa usar várias redes ou iniciar várias reproduções.

**Manifestos de add-ons.** O repositório lê uma fotografia coerente de perfil, lista, habilitação e nomes. Reserva o trabalho por instalação antes de entrar na fila e compartilha uma consulta compatível já em andamento. A conclusão de uma resposta atualiza a lista sem reiniciar o lote. A remoção, a desativação ou uma troca de proprietário invalidam trabalhos antigos. Há até três buscas concorrentes, com os limites de tráfego anteriores por origem. O tempo de atualização é individual, em memória. Uma instalação nova, uma revalidação explícita ou a leitura de dados legados ao reiniciar ainda podem exigir consulta. Uma resposta com no-store fica fora do cache persistente de manifestos.

A nova tentativa automática de manifesto ausente após 502 é limitada a uma por origem e lote. A espera indicada pelo servidor para um 502 protege o GET correspondente. Os controles por origem de 429 e 503 continuam separados. Renovações equivalentes só compartilham trabalho na sessão correspondente. A renovação dirigida usa a instalação conhecida. A montagem do endereço da página local foi conferida em 48 combinações. A validação do navegador e a da TV podem gerar pedidos separados. O ciclo de atualização das playlists de mídia HLS continua ativo.

**Privacidade.** Quando a gravação local está habilitada, o histórico distingue manifesto, validação e repetição. O campo HTTP discrimina envios observados no cliente, cache, pausa local e revalidação. Uma revalidação pode também contar como envio. O número de consultas lógicas pode incluir um cancelamento. A confirmação de recebimento no ensaio vem do servidor local. Mantiveram-se a limpeza, o isolamento e o limite de 160 observações de add-ons por sete dias e por perfil. Foram retirados endereços e mensagens sensíveis de registros específicos, inclusive do interceptor opcional de rede do Sentry.

## Medições de manifestos

Três rodadas com servidor HTTP local, dados sintéticos, respostas sem cache e seis destinos quando indicado. O controle usa as medições da auditoria anterior. Os resultados completos estão em [manifestos.csv](C46/validacao/local/manifestos.csv).

| Caso | Pedidos C45 | Pedidos C46 |
|---|---:|---:|
| Seis saudáveis | 17 em cada rodada | 6 em cada rodada |
| Um erro 502 persistente entre seis | 17, 17 e 18 | 7 em cada rodada |
| Reativar uma instalação | 3 | 1 |
| Quatro validações idênticas simultâneas | 4 | 1 |
| Cinco registros antigos e uma ausência com falha | 1 | 7 |

No caso saudável houve 64,7% menos pedidos e cada destino recebeu exatamente um. No caso misto, a C45 deixou cinco registros antigos sem atualização. A C46 atualizou os cinco e tentou duas vezes o ausente. Os contadores de envio da bancada C46 coincidiram com as contagens do servidor. Estes resultados medem o trabalho do repositório em laboratório. Não representam uma estimativa do tráfego total da TV.

Em [2.160 cenários virtuais](C46/validacao/local/permutacoes.json) por versão, a C46 realizou seis consultas nas 720 ordens saudáveis, seis nas 720 ordens com uma falha de transporte persistente e sete nas 720 ordens com 502 transitório. Recuperou os seis resultados em todas as variações transitórias. A concorrência máxima foi três.

## Continuidade ao vivo

A verificação opcional acorda quando o trabalho termina e reavalia a validade antes de encerrar a fonte atual. Na abertura verificada, o período HLS segura as amostras até a revalidação do destino e a confirmação da posição solicitada. Se a evidência deixar de servir antes de fechar a origem, ela permanece tocando. Se a origem já tiver sido liberada, a abertura pode ser interrompida. A interface oferece voltar quando a origem ainda está identificada, aceitar o risco por ação explícita ou sair. Não há garantia de troca contínua nessas condições.

Continuam os limites de 1.600 ms de validade e pelo menos 800 ms restantes para confirmar a escolha, 12 requisições e 2 MiB de sondagem, 2.200/850 ms no retorno natural e 120 ms para estabilização do player. O diagnóstico inclui as etapas de configurações e preparação. Foram mantidas a âncora e a margem de segurança da C45.

A [bancada local](C46/validacao/local/barreira.csv) executou 224 casos com o período real e dois fluxos simulados. Os 12 elegíveis liberaram as duas faixas no alvo previsto. Nos 212 restantes não houve passagem das chamadas de leitura simuladas. A simulação cobre expiração antes e durante a leitura, mudança de contexto, busca que retorna outra posição, erro, interrupção e janela inválida. A reexecução de bancada, âncoras, transporte, janelas, repetição e retornos produziu seis CSV idênticos aos da C45, incluindo 24/24 referências históricas. Isso não mede o momento físico em que o painel acende ou o alto-falante toca.

## Resultado no Android TV

O laboratório usou Android TV API 36 x86_64, fontes sintéticas e a C45 como controle. A compilação ARM para a televisão foi verificada separadamente. As [98 trocas da rodada final](C46/validacao/cenas.csv) incluem 49 por versão. Os três casos principais têm 12 pares cada em ordens alternadas. A coluna de desvio compara a cena observada na retomada conjunta com a referência da troca.

| Cenário | Mediana C45 | Mediana C46 | P90 C45 → C46 | Desvio C45 → C46 |
|---|---:|---:|---:|---:|
| Atraso simulado | 1.742,5 ms | 1.804,5 ms | 3.329 → 2.495 ms | +0,646 → +0,605 s |
| Trecho comum | 1.491,5 ms | 1.681 ms | 2.188 → 2.111 ms | +0,646 → +0,563 s |
| Sem reserva suficiente | 1.580 ms | 1.409 ms | 2.102 → 2.168 ms | −41,896 → −41,792 s |

As duas versões confirmaram 24/24 casos elegíveis. As medianas por versão aumentaram 62 e 189,5 ms nos dois primeiros cenários. Ao subtrair o tempo da C45 do da C46 em cada par antes de calcular a mediana, as diferenças foram −137, −53,5 e +12,5 ms, respectivamente. A C46 demorou mais em 5, 4 e 6 dos 12 pares. A dispersão e a ordem de execução influenciam as estatísticas. A [rodada preliminar](C46/validacao/preliminar/README.md) passou nos oito trabalhos de reprodução e teve também 24/24 confirmações elegíveis, mas falhou em um teste de interface. As medições das duas rodadas foram analisadas separadamente. Foram obtidos 24 pares por caso somando as rodadas, aquém da meta exploratória de 30. Não houve ensaio C45 contra ela mesma nesta etapa. Os dados não permitem prometer uma redução geral de latência.

Na troca direta sem margem, a reserva mediana na cena equivalente ficou em 2,855 s na C46, diante dos 31,5 s necessários. Forçar uma troca continua podendo pular cenas. Nos [retornos individuais](C46/validacao/retorno1.csv) e nos percursos longos, os desvios foram os seguintes.

| Retorno | C45 | C46 |
|---|---:|---:|
| Direto | +36,495 s | +35,744 s |
| Após ida e volta | +44,586 s | +45,796 s |
| Equivalência confirmada | +0,584 s | +0,501 s |
| Referência de relógio sem equivalência | −5,547 s | −6,173 s |

O retorno confirmado levou 1.801 ms na C45 e 1.895 ms na C46. Cada linha de retorno representa uma amostra por versão. A medição de correspondência automática e o ensaio de barreira não validam todas as etapas de um acionamento manual no controle físico.

### Reprodução sob demanda e HTTP

O [ensaio persistente de VOD](C46/validacao/vod.csv) simulou recuo para 142,138 s, pausa, reconstrução e retomada. A C46 conservou 142 s durante a falha, recebeu seis respostas 502, retomou em 23,618 s e reabriu em 143,422 s. O ensaio publicado da C45 levou 23,598 s com seis respostas. A diferença de 20 ms entre rodadas é insuficiente para concluir melhora ou regressão. No ensaio transitório da rodada final com controle, a retomada com um 502 levou 1.483 ms na C45 e 1.630 ms na C46. Os testes diretos e transitórios agendaram o vídeo em 142 s. As oito execuções de intervalos e persistência passaram em 16 verificações.

## Qualidade, configuração e limites

| Conferência | Resultado da revisão final |
|---|---|
| FullDebug | 4.327 aprovados, 4.306/4.306 anteriores preservados, 21 adicionais |
| FullRelease, seleção do projeto | 958 aprovados, 929/929 anteriores preservados, 29 adicionais |
| Android TV | 104/104, incluindo os 101 anteriores por método e cenário |
| Ensaios extras de seletor e navegação | 48 verificações em oito configurações e 8 durante a reprodução |
| Capturas do seletor | 168 PNG em 720p e 1080p, escala 1,0 e 1,25, leitura nos dois sentidos |
| Migração e reinício | 6/6 em BLOCK, ASK e ALLOW, com o DNS ligado e desligado |
| Reinícios | 6,805 a 7,844 s até prontidão. Nenhum ANR ou encerramento nativo registrado |
| Testes de reinício do laboratório | 11/11 e seis grupos históricos de controle |
| Identidade ARM | 28/28 bibliotecas ELF32 idênticas e permissões preservadas |

O único teste ignorado em Debug foi o de taxa de quadros dependente de URL externa. As capturas foram verificadas automaticamente e inspecionadas visualmente por amostragem. Os 168 arquivos PNG coincidiram nas duas execuções com o mesmo código do aplicativo. Os 1.100 arquivos dos dois APKs sem assinatura também foram comparados. A única diferença interna foi o registro da revisão de controle de versão.

A primeira revisão local passou em 128 testes específicos. Ao ampliar para a suíte completa, dez casos anteriores falharam. Nove usavam controladores simulados em que a renovação não chegava ao repositório e um conferia o campo final do diagnóstico. O compartilhamento passou a pertencer à sessão de recuperação e a linha de tempos voltou a terminar em PAIR. Preservaram-se as asserções dos dez testes. As rodadas isoladas de 63 e 47 casos passaram, seguidas dos 4.327 casos FullDebug aprovados localmente e 958 FullRelease no Actions.

As execuções iniciais 52408032369 e 52408037723 foram substituídas. A execução 52409358930 foi reiniciada após uma instalação demorada de dependências no executor. Na revisão b1b4343f5fa2969c4d97f3a25a5c6bbaace5d184, o build 52409354617 passou, mas o laboratório 52411202639 identificou um problema no novo teste de DNS. A interação por toque não exibiu a terceira linha. A atualização seguinte alterou somente DnsDiagnosticLayoutTest.kt, passando a verificar as duas linhas iniciais, o foco, o comando OK do controle, a expansão e o recolhimento. A compilação e o laboratório foram repetidos na revisão final.

O perfil de referência continua com buffer de 15/45/5/3 s, histórico de buffer de 0 s, memória nativa do ExoPlayer, gerenciamento automático e alvo de 200 MB, sem ampliar o buffer, sem cache VOD em disco e sem ativar a rede paralela personalizada. O DNS selecionado continua configurável, com Cloudflare no perfil informado. Não houve alteração dos padrões para impor essas preferências. As migrações exercitaram três perfis, favoritos, histórico, retomada, isolamento, controles e permissões. Não houve leitura ou alteração direta da configuração da televisão.

Os diagnósticos físicos da C45 não acompanharam este lote. Os ensaios não acessaram contas, links privados ou add-ons VIP. A redução de tráfego não altera as regras dos provedores. O aviso compartilhado do BestCine restringe o uso a aplicativos originais. Para testar o Plus, use conteúdo próprio ou um serviço que autorize aplicativos modificados.

Na TCL, instale sobre a C45 e mantenha a configuração para comparar. Guarde os registros antigos antes de limpar apenas os diagnósticos. Teste o foco da lista enquanto chegam novas fontes, abra um episódio, recupere um filme depois de um recuo e use o teste manual de DNS. Em uma transmissão autorizada, teste primeiro “Verificar antes de trocar” nos dois sentidos. Anote a posição visual, a presença de áudio, o tempo até a retomada e se a fonte anterior foi mantida. Evite compartilhar links, tokens ou dados pessoais ao enviar registros.

## Assinatura e publicação

Publicação como pré-lançamento em 2026-12-29T01:04:46Z. O APK foi conferido com apksigner, aapt2 e zipalign. A verificação comparou as 1.100 entradas de conteúdo do artefato sem assinatura com o assinado. A cópia anexada ao rascunho e o download público foram comparados byte a byte com o APK assinado.

| Propriedade | Valor |
|---|---|
| Tag | `tcl-p755-candidato-46` |
| Tamanho | 72.819.185 bytes |
| Assinatura | APK v2 e v3, um signatário |
| SHA-256 do certificado | `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d` |
| SHA-256 do APK | `466434135caa317d192b067adb7c780d84e6bd7e1463b1c74f96243f58322d84` |

[Compilação e JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52416293079) · [Android TV](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52416296400) · [Assinatura](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52421753308) · [Verificação e envio](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52422014947)

[Recibo técnico](C46/validacao/recibo.json) · [Publicação verificada](C46/validacao/publicacao.json) · [Cobertura](C46/validacao/cobertura.json) · [Testes](C46/validacao/testes.json) · [Tempos e dispersão](C46/validacao/tempos.json)
