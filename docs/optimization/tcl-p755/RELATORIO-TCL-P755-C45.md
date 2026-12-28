# NuvioTV Plus para TCL P755 · C45

**1.2.0-beta.4-tcl-c45** · código 1130 · Android TV ARM 32 bits · branch `nuviotv-tv-p755`

[Baixar o APK da C45](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-45/NuvioTV-Plus-TCL-P755-Candidato-45.apk) · [Publicação](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-45) · [Evidências e reprodução dos ensaios](C45/validacao/README.md)

## O que muda ao assistir

Com uma transmissão ao vivo saudável, **Manter fonte atual** continua com o foco inicial. Quando a verificação está disponível, **Verificar antes de trocar** vem antes da opção direta. Ao retornar à fonte anterior, primeiro é preciso pedir a verificação. Se ela falhar, a fonte atual continua tocando e a interface oferece **Trocar com risco de salto**. Durante a espera, o controle permite cancelar. A troca direta continua disponível na ida. Em modos sem verificação, como reprodução em túnel, a interface mantém o aviso de risco.

A proteção atua antes da troca. A playlist HLS pode mudar entre a verificação e a abertura. Ao abrir a nova fonte, o player precisa confirmar os bytes e a margem novamente. Se a prova se perder nessa etapa, o player pode iniciar no ponto padrão da nova janela. A recuperação automática de uma transmissão indisponível continua priorizando a mesma fonte antes de uma alternativa. A C45 não exige confirmação interativa durante a recuperação.

## Critérios de continuidade

- **Retorno de blocos longos para segmentos curtos.** A análise admite uma terceira leitura curta para excluir um grupo concorrente. As leituras de 1.504 bytes só eliminam alternativas. Para reconhecer a cena, o grupo completo precisa corresponder em duração, relógio e SHA-256 dos corpos ordenados. O limite conjunto permanece em 12 requisições, 2 MiB e 1.600 ms. A verificação antecipada exige pelo menos 800 ms restantes. Permanecem as restrições de HTTPS, origem, cabeçalhos, imutabilidade, intervalos e validade da janela.
- **Trecho com atraso intencional.** Quando a leitura começa no terceiro segmento de um bloco de cinco, exige-se a cena entre dois vizinhos, três corpos únicos, durações iguais, relógios consecutivos, alinhamento TS, ponto inicial do grupo compatível e hashes integrais dos três corpos. A parte desconhecida fica fora do destino. A posição automática exige a reserva do player, de duas durações-alvo mais 1,5 segundo. A regra vale para uma única variante elegível.
- **Pular trecho repetido.** Um segundo uso do trio permite um salto manual no penúltimo segmento do bloco. É necessário conhecer toda a cauda restante da janela e confirmar o relógio sem interrupção. A ação some se a prova deixar de ser válida e pode voltar na mesma janela de observação de até 60 segundos, sem repetir o aviso. O clique recalcula o alvo e exige pelo menos dois segundos de ganho. Nenhum salto tardio automático foi introduzido.
- **Diagnósticos.** A decisão registra retorno, verificação, estado da prova dos três corpos e recusa por tempo insuficiente. Com diagnóstico ativo em uma troca compatível, `SCENE FRAME` separa o primeiro PTS informado antes da renderização da posição do evento, do atraso do callback e dos descartes. A abertura da cobertura e o relógio de áudio são eventos distintos. O PTS é o instante previsto de apresentação do quadro em relação ao início do período. Pode faltar em algumas trocas. O callback não comprova o quadro efetivamente visível no painel. Os novos campos não incluem URLs ou credenciais.

## Verificação local com mídia sintética

| Ensaio | C44 | C45 |
|---|---:|---:|
| Grupos únicos reconhecidos em memória | 900/960 | 960/960 |
| Duplicações rejeitadas | 960/960 | 960/960 |
| Posições de auditoria das duas janelas | 30/32 | 32/32 |
| Reexecução dos 24 registros da investigação anterior | 23/24 | 24/24 |

A ocorrência histórica `CAAC-3-C44-0` tinha início no segmento 57, janela 53 e posição 17.758 ms. A C45 encontrou 116.857 ms no destino. O trio comprova a parte conhecida, sem presumir o conteúdo dos dois segmentos anteriores. As 96 variantes de janela com mudança, falta de dados ou cancelamento ficaram sem prova positiva. As 960 combinações usam variações dos mesmos grupos e âncoras. Não representam 960 canais independentes.

As 978 linhas de controle da C44 permaneceram idênticas. A nova bateria manual confirmou 24/24 destinos válidos e recusou 216/216 controles negativos, inclusive relógio alterado, expiração, releitura, vizinho alterado e recuperação automática. O ensaio de transporte rejeitou respostas privadas, `no-store`, cookies, intervalos incorretos e servidores que ignoram Range. Os testes em memória isolam a lógica de identificação. Só os ensaios Android incluem preparação do player, rede simulada e decodificação.

## Trocas no Android TV

O laboratório registrou 98 trocas sintéticas, 49 por versão. Nos grupos pareados, cada versão fez 12 trocas por cenário, alternando a ordem das versões. O deslocamento visual mede a diferença entre cenas observadas na retomada conjunta de áudio e vídeo. Um valor positivo significa avanço. O tempo de retomada mede o intervalo desde o comando. O teste direto exercita o player sem a escolha protetora do diálogo.

| Cenário | Cena C44 | Cena C45 | Retomada C44 | Retomada C45 |
|---|---:|---:|---:|---:|
| Direta com reserva insuficiente, mediana | −41,771 s | −41,562 s | 1.987,5 ms | 2.320,5 ms |
| Atraso intencional, mediana | +0,980 s | +0,959 s | 3.162,5 ms | 3.269,5 ms |
| Trecho compartilhado, mediana | +0,751 s | +0,626 s | 2.369 ms | 2.079,5 ms |
| Retorno direto sem prova, 1 por versão | +36,537 s | +35,869 s | 2.028 ms | 1.546 ms |
| Retorno após ida, 1 por versão | +47,589 s | +46,171 s | 2.280 ms | 1.478 ms |
| Retorno com prova, 1 por versão | +0,584 s | +1,084 s | 1.434 ms | 2.684 ms |
| Retorno apenas com relógio, 1 por versão | −5,964 s | −5,881 s | 1.405 ms | 2.339 ms |

**O limite de continuidade permanece nas trocas forçadas.** Na C45, a cena de ida tinha mediana de 2,830 s de reserva e a margem exigia 31,500 s. Forçar uma busca nesse ponto colocaria a estabilidade em risco. A C45 prioriza manter a fonte saudável. Na ausência de equivalência, trocar mesmo assim ou recuperar uma fonte que já caiu pode gerar perda ou repetição de cenas.

O resultado principal foi **24/24 confirmações elegíveis em cada versão** nesta rodada. O controle da C44 também conseguiu os 24 acertos desta vez. A diferença em relação aos 23/24 originais é compatível com a variação das leituras. O benefício específico do novo caso de dois segmentos ausentes foi verificado reproduzindo as entradas históricas. Na auditoria de retorno comprovado houve `MATCH` e `CONFIRMED` nas duas versões. A coluna de ação da interface ficou sem registro nesses dois casos. Não se deve concluir a partir de uma única amostra que o primeiro quadro foi exato.

**Tempos que merecem acompanhamento.** A mediana de retomada subiu 333 ms na ida sem margem e 107 ms no caso com atraso. Caiu 289,5 ms no trecho compartilhado. A C45 foi mais lenta em 8, 9 e 3 dos 12 pares, respectivamente. No retorno com prova, a única amostra demorou 1.250 ms a mais. Não há evidência suficiente para atribuir essas diferenças a um componente específico ou extrapolar para a televisão. A prioridade nos testes físicos é medir o retorno verificado e a continuidade da fonte mantida.

[Dados por troca](C45/validacao/cenas.csv) · [Auditoria dos retornos](C45/validacao/retorno1.csv) · [Comparações pareadas](C45/validacao/tempos.json)

## Recuperação de vídeo sob demanda

A alteração cobre erro 502 na entrada HTTP de mídia progressiva durante recuo por quadro de sincronização anterior. A marca pertence à tentativa, expira em 30 segundos e é encerrada quando a busca é confirmada ou substituída. HLS, DASH, BDAV, loopback e faixas auxiliares não recebem essa regra. Para `Retry-After` positivo de até 5 segundos, as duas tentativas internas respeitam o maior prazo entre servidor e Media3. No terceiro erro, ou para prazo maior, a recuperação externa assume a espera. Sem prazo positivo válido, vale o comportamento anterior.

| Medição do cenário persistente | C44 publicada | C45 |
|---|---:|---:|
| Busca até primeiro erro final | 15,158 s | 6,095 s |
| Segundo ciclo de carga | 15,043 s | 6,045 s |
| Respostas HTTP 502 | 14 | 6 |
| Comando de busca até a amostra de reprodução | 41,824 s | 23,598 s |
| Posição preservada | 142,000 s | 142,000 s |
| Posição na reabertura | 143,967 s | 143,651 s |

A redução observada foi de **18,226 s (43,6%)**. A C45 respeitou os intervalos de 3.015, 3.004, 3.066, 3.005 e 3.003 ms. O teste manteve o servidor em falha até dois erros do player, pausou, liberou o serviço e pediu Play. Houve reconstrução do player e progresso de vídeo e áudio. A diferença inclui o encerramento mais cedo da falha injetada. Comparação entre duas execuções de suíte, uma por versão, sem estimar o ganho para uma queda de duração fixa. Depois de Play ainda decorreram 7,628 s até a amostra. [Cronologia da C45](C45/validacao/cronologia-502.txt) · [Controle C44](C44/validacao/vod.csv).

Na comparação lado a lado de busca sem falha, o tempo passou de 1,295 para 1,328 s. Com um único 502 sem cabeçalho, passou de 1,679 para 1,690 s. Cada medida é uma execução. A política específica da C45 não se aplica a esses dois casos.

## Compatibilidade e validação

| Verificação | Resultado |
|---|---:|
| FullDebug JVM | 4.306 aprovados, 1 ignorado |
| FullRelease JVM, seleção do fluxo TCL | 929 aprovados |
| Testes aprovados da C44 preservados por nome | 4.300/4.300 e 923/923 |
| Novos testes da C45 em cada variante | 6/6 |
| Android TV API 36 x86_64, suíte e painéis | 101/101 |
| Atualizações com perfis, reabertura e reinício | 6/6 |
| Temporizador com escalas 0, 0,5 e 1 | 3/3 |

O caso ignorado em Debug é o teste de taxa de quadros do `FrameRateUtilsAfrTest` dependente de URL externa. As seis migrações FullDebug cruzaram os modos de acesso HTTP com DNS ligado e desligado. Verificaram três perfis, histórico, favoritos, progresso, preferências, permissões, buffer e isolamento. Os seis reinícios passaram com motivo de saída `NONE` e prontidão entre 6,078 e 8,839 s. As migrações são de emulador. O pacote ARM foi conferido separadamente.

Não foram alterados o perfil de buffer 15/45/5/3 s, histórico 0 s, gerenciamento automático com alvo de 200 MB, memória nativa, DNS Cloudflare, opções de cache e rede, proteções dos add-ons nem os dados dos usuários. Os valores são os do perfil de referência. A atualização não força esses valores sobre outros perfis.

## Publicação e integridade

[Compilação e JVM](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52359584730) · [Laboratório Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52361695814) · [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52369769353) · [Envio do APK](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52370120283)

O GitHub publicou a candidata de testes em 2026-12-28T19:38:05Z (UTC), sob a tag `tcl-p755-candidato-45`. O pacote `com.nuvioplus.tv.tclp755` usa `armeabi-v7a` e tem 72.810.993 bytes. A instalação sobre a C44 conserva a identidade do aplicativo e aumenta o código de 1129 para 1130.

| Referência | Valor |
|---|---|
| Controle C44 | `02906b16c0dd2b481f222332d517cbc1ab51c4f9` |
| Base com relatório da C44 | `4e57a289e587f8c8b331ce3c940689a380c89745` |
| Código da C45 incluído no APK | `5e500b72d2dc09b9135b8705de99d70b6ba0fff7` |
| SHA-256 do APK sem assinatura | `ac99c4512cb6e250c8e8446c72b49ef7523b82df056fc5c68657621d29839c50` |
| SHA-256 do APK público | `c88510c068730fc0dc5b23d6e49269c07a493d4ef0d1fe8a22131f7f331ed218` |
| SHA-256 do certificado da C44 e da C45 | `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d` |

O download público sem autenticação foi idêntico, byte a byte, ao APK assinado. A verificação com as ferramentas Android 35.0.0 confirmou assinaturas v2 e v3, um único signatário, alinhamento e revisão embarcada. As 28 bibliotecas nativas são idênticas às da C44. As 1.100 entradas de conteúdo comparadas antes e depois da assinatura têm os mesmos hashes. O [recibo](C45/validacao/recibo.json) detalha as bibliotecas. O [registro da publicação](C45/validacao/publicacao.json) e os [19 artefatos auditados](C45/validacao/artefatos.tsv) identificam os arquivos verificados.

Durante a preparação local, a biblioteca pré-compilada de Usenet ausente foi restaurada no cache local, fora do histórico Git. A compilação distribuída foi feita pelo Actions. Uma [primeira execução do laboratório](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/52359590888) foi cancelada e substituída pela execução completa no mesmo SHA. Apenas a execução completa da C45 entrou nas comparações Android.

## Testes físicos recomendados

1. Instalar o APK sobre a C44, mantendo dados e preferências. Salvar os diagnósticos anteriores e limpar apenas os diagnósticos de teste.
2. Em ESPN e SporTV, usar a verificação de 01 para 03 e de 03 para 01. Registrar o relógio do evento antes e depois e se a transmissão atual foi mantida. Repetir na ordem inversa.
3. Se ocorrer repetição, testar o botão manual apenas quando oferecido. Guardar os diagnósticos de decisão e, se possível, um vídeo da troca para comparar com o primeiro quadro observado.
4. Em um episódio, recuar dez segundos, pausar, retomar e reabrir. Verificar áudio, vídeo e progresso. Registrar separadamente falhas reais do serviço.

A confirmação em BestCine e na TCL P755 física continua pendente. Fontes com edições diferentes, anúncios, transcodificação, janelas incompatíveis ou dados insuficientes podem impedir uma equivalência segura.
