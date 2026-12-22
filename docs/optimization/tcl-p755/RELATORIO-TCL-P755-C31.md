# NuvioTV Plus · TCL P755 · Candidato 31

[Baixar o APK FullRelease ARM32](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-31/NuvioTV-Plus-TCL-P755-Candidato-31.apk) · [Recibo técnico](C31/validacao/recibo.json) · [Conferência e métodos](C31/validacao/README.md)

**A C31 elimina duas causas reproduzíveis de falha em fontes válidas.** Uma rota HTTPS elegível voltou a receber o campo público exigido pelo servidor. Vídeos HLS gravados puderam usar um segmento de uso único sem consumi-lo antes da reprodução. A C31 também preservou a instância do player em dois cenários persistentes. O tempo sem avanço de áudio e vídeo nesses casos continuou perto de 24 segundos.

## Para testar na TCL

1. Instale sobre a C30. Se o Android recusar, mantenha a versão e os dados atuais e fotografe o aviso. Confira login, perfis, progresso, DNS e autorização HTTP.
2. Teste o SporTV na mesma fonte pelo ExoPlayer. Observe o relógio do canal numa troca, faça outra depois de uma pausa e repita após voltar 30 s. Registre o add-on e se a reprodução seguiu sozinha.
3. Teste um episódio com legendas, avanço rápido, pausa e retomada. Compare a voz com o movimento dos lábios. Se disponível, confira HDR e a saída de áudio habitual.
4. O Log avançado ativo registra automaticamente os eventos. **Marcar problema** é opcional. Se possível, após uma anomalia deixe o vídeo seguir mais 30 s. Fotografe o resumo, a rede, os incidentes e os dados de áudio e vídeo em **Ajustes → Reprodução → Log avançado de reprodução**. Não é necessário exportar arquivos da TV.

## O que mudou

| Área | Alteração | Limites de segurança e compatibilidade |
|---|---|---|
| Identificação da página | HLS e DASH podem enviar Origin e Referer públicos declarados pela fonte em GET e HEAD. | Exige HTTPS entre origens elegíveis do mesmo site em portas padrão, ou um primeiro redirecionamento direto validado por TLS. Nessa nova regra, um subdomínio de reprodução permitido exige Origin público correspondente. Continuam isolados cookies, autorização, campos personalizados e páginas com caminhos privados. A exceção anterior da C29 para Referer público em HLS continua separada. |
| Cabeçalhos inválidos | Codifica endereços internacionais reconhecidos, rejeita controles, nomes inválidos e valores opacos que o OkHttp recusaria. | Não cria valores ausentes, não tenta outros agentes de usuário, não troca DNS e não desliga a validação de certificados. |
| Vídeo gravado | Usa a leitura normal de segmentos TS elegíveis para detectar a necessidade de parâmetros H.264. Recupera SPS/PPS da primeira parte e corrige os intervalos físicos em uma retomada. | Uma abertura intermediária pode requerer uma leitura limitada da primeira parte. O índice tem limites por item. Listas grandes ou ambíguas podem usar o caminho legado. Não remonta nem recodifica os quadros. |
| Erro e recuperação | Evita interromper a transmissão se a reserva ou a posição voltou a avançar durante a espera. Com o player inativo após 404 de segmento HLS ao vivo e sem fonte nova, pode reaproveitar um transporte ainda válido na mesma rede. | Preserva o orçamento de tentativas, as esperas do servidor e os caminhos de troca de fonte e de rede. A preparação de uma fonte ainda pode interromper a reprodução. |
| Continuidade ao vivo | Identifica uma janela comum em listas com cortes diferentes do mesmo TS HTTPS usando limites de bytes contíguos e três ou mais referências temporais compatíveis ao redor da cena. | Rejeita lacunas, chaves, descontinuidades, durações divergentes e margem insuficiente. Na ausência de vínculo, mantém as regras da C30. |
| Vídeos progressivos | Distingue intervalo inválido, troca de tamanho e mudança de ETag forte. No último caso pode reabrir o vídeo uma vez por sessão em uma posição temporal válida, após o primeiro quadro. | A reabertura automática específica exige vídeo gravado, sem cache nem leitura paralela. Não aceita combinar bytes de representações diferentes. |
| Concorrência | Publica o registro do bloco antes de iniciar o trabalho. No encerramento, cancela a chamada de rede e deixa o fechamento do leitor com a thread que lê. Libera o bloco também em saídas excepcionais. | Mantém o número de conexões, tamanhos e limites anteriores. Não altera o caminho audiovisual, buffers de reprodução ou decodificação. |
| Log avançado | Registra decisões sobre cabeçalhos, tipo provável de recurso quando reconhecível, intervalo, sonda, inicialização de vídeo e ação do player. | Não grava os valores dos cabeçalhos, URLs ou ETags nesses novos campos. A classificação por extensão é um indício. |

## Comparação com o NuvioTV oficial

A [bancada](C31/validacao/bancada/lab/Audit.kt) exerce leitores extraídos do [NuvioTV 1.1.1](https://github.com/NuvioMedia/NuvioTV/tree/4cb3e3492a1e17a911702e74926bedecd593edea) e os leitores das duas compilações do Plus. As respostas são programadas em servidores controlados. Esses resultados não atribuem ao DNS, à operadora ou a um add-on a causa de uma falha na televisão.

| Ensaio sintético | Oficial 1.1.1 | C30 | C31 |
|---|---|---|---|
| Terceiro segmento exige Origin após redirecionamento HTTPS | 200, 3 íntegros | 404, 2 íntegros | 200, 3 íntegros |
| Mesmo caminho exige página pública de TV e declara Origin correspondente | 200 | 404 | 200 |
| Terceiro segmento de fato indisponível | 404 | 404 | 404 |
| Destino exige página com caminho privado | 200 | 404 | 404, proteção mantida |
| Destino recebe campos privados fictícios na troca entre servidores HTTPS | Sim | Não | Não |
| HLS gravado normal, incluindo a lista | 4 pedidos | 5 pedidos | 4 pedidos |
| Segmento de uso único | 3 íntegros | 404, 1 íntegro | 3 íntegros |
| Limite na segunda leitura do mesmo trecho | 3 íntegros | 429, 1 íntegro | 3 íntegros |

Consulte [as leituras da C30](C31/validacao/rede/C30), [as da C31](C31/validacao/rede/C31) e [as verificações de controle](C31/validacao/verificar-rede.py). Em mudança HTTP entre portas não autorizada para Origin, o servidor que exige o campo ainda recusa a solicitação. Um Referer em subdomínio isolado também pode ser retido. Não há garantia de compatibilidade universal.

## Qualidade e continuidade

Nos quatro cenários locais de H.264 e AAC, a abertura normal ou no segundo segmento, com e sem parâmetros ausentes, produziu os mesmos hashes decodificados da referência. Foram comparados 72 quadros de vídeo 1920 × 1080 e 141 quadros de áudio na segunda parte. [Verificação audiovisual](C31/validacao/av.txt).

O [laboratório Android TV](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51034343734) executou os APKs FullDebug x86_64 em API 36, com mídia sintética. Foram 18 cenários em cada edição, sem término definitivo nos casos testados. As medições abaixo são observações individuais de emuladores distintos. [Tabela completa](C31/validacao/ab.csv).

| Cenário | C30 | C31 |
|---|---|---|
| 404 persistente | 2 players, 3 erros, intervalo máximo de 23,994 s | 1 player, 3 erros, intervalo máximo de 23,737 s |
| Trecho ausente da janela | 2 players, 3 erros, intervalo máximo de 23,751 s | 1 player, 3 erros, intervalo máximo de 23,630 s |
| Troca ao vivo sem referência comum | Recuo observado de 41,654 s | Recuo observado de 41,577 s |
| Seis trocas com referências compartilhadas | Desvios de +17 a +525 ms | Desvios de +7 a +702 ms |

A C31 manteve as três tentativas nos incidentes persistentes. Reduzir a recriação do player não eliminou o intervalo sem avanço. A correção de intervalos de bytes foi comprovada em um teste separado de duas listas do mesmo arquivo. O teste mapeou 13,001 s para 55,001 s. Ele não corresponde à troca entre arquivos sem vínculo.

Na verificação estrita de dimensões de saída faltou **uma amostra em 1.962** na C31. As outras 1.961 informaram 1920 × 1080. Todas informaram 1×. A C30 informou 1920 × 1080 a 1× nas 2.218 amostras. A falta de metadados ocorreu 106 ms antes do primeiro erro na transmissão persistente, com formato e contadores de vídeo indisponíveis. A imagem marcada 5.398 estava presente. O exame independente confirmou a marca e os 8.632 quadros de entrada em Full HD. A resolução de saída daquele instante permanece desconhecida. [Amostra e contexto](C31/validacao/amostras.json).

## Comparação no mesmo emulador

No ensaio inicial, as maiores lacunas de progresso durante a troca ficaram maiores na C31 do que na C30. As versões rodaram em máquinas diferentes. Os resultados se inverteram em relação ao primeiro laboratório. Por isso, uma [execução adicional](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51041448047) alternou as versões na mesma TV emulada, com ordens C30–C31–C31–C30 e C31–C30–C30–C31. A medição aqui vai do comando de troca até o primeiro avanço conjunto detectado de áudio e vídeo.

Foram 72 trocas, organizadas em 36 pares. A C31 retomou antes em 24 e depois em 12. A mediana das diferenças foi de −148,5 ms. As medianas separadas por ordem foram −132,5 ms e −157 ms. A variação individual foi de 1.320 ms a favor até 1.402 ms contra a C31. O pico de descartes observado também variou, de dez a menos a doze a mais. A amostragem não permite prometer uma redução de tempo ou de descartes na TV física.

Todos os pares tiveram continuidade após a troca, com 1920 × 1080 e 1× nas amostras ativas avaliadas após a retomada. No cenário sem referência, a mediana do recuo foi de 42,002 s na C30 e 42,224 s na C31. A abordagem nova de identificação por intervalos não se aplica a essas fontes. [Trocas](C31/validacao/trocas.csv) · [Diferenças](C31/validacao/diferencas.csv) · [Resumo](C31/validacao/pares.json).

## Validação e distribuição

- A [primeira execução](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50953846285) falhou em uma prova de encerramento concorrente. Foram devolvidos 33 dos 34 blocos simulados. A reprodução controlada expôs uma corrida no registro e um conflito de fechamento e leitura no Okio. A [correção](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/5f47775ae8820f883f46441ae9de8c21ee380075) incluiu dois testes adicionais. [Primeiro laboratório](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50953863260).
- Localmente, [134 testes dirigidos](C31/validacao/local.json) passaram. A classe do leitor paralelo passou nos 11 casos. Cem repetições aleatórias do encerramento passaram. Os 29 métodos do replay e as asserções dos arquivos de rede foram verificados nas duas revisões de referência. O ensaio com mídia regenerada reproduziu os resultados.
- No [GitHub Actions](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51034325026), 4.137 casos FullDebug e 622 casos FullRelease dirigidos passaram. Um teste externo FullDebug de taxa de quadros exige credenciais de debrid e permaneceu ignorado. As checagens da configuração pública do backend e do TMDB passaram. Não foi feito login com uma conta pessoal.
- Foram 84 testes Android TV e 24 etapas de migração nas seis combinações de DNS e permissão HTTP. Foram conferidos os perfis e dados locais na instalação, atualização, reabertura e reinicialização. [Resultados](C31/validacao/results.json).
- O APK distribuído é FullRelease minificado, exclusivamente armeabi-v7a, pacote `com.nuvioplus.tv.tclp755`, versão `1.2.0-beta.4-tcl-c31`, código 1116. O [commit compilado](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/5f47775ae8820f883f46441ae9de8c21ee380075) é o destino da tag de publicação. Foram verificadas as assinaturas v2 e v3, a igualdade do certificado com a C30 e as 28 bibliotecas nativas. Todos os conteúdos comparáveis permaneceram iguais após a assinatura.
- [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51050043390) · [Envio do APK](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/51050246976) · [Pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-31). O APK baixado do link público foi comparado byte a byte com a saída assinada. SHA-256 `0526bb5a3dc20527eae4dd18516a3470c1382fd4ccdf31b4b155f1628f466f04`.

A TV física ainda precisa confirmar a instalação sobre a C30, a estabilidade em transmissões longas, o sincronismo, o HDR, a saída de áudio e a fluidez dos comandos. As medições do emulador não comprovam esses resultados na TCL P755.
