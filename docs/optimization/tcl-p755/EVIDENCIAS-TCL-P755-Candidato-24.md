# NuvioTV Plus TCL P755 | Candidato 24

## Decisão

**[Baixar o APK C24 verificado](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-24/NuvioTV-Plus-TCL-P755-Candidato-24.apk) · [Pré-release para teste](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-24)**

Aprovada como candidata de teste pela correção de supervisão de VOD e pela espera de rede. A continuidade ao vivo mantém limitações conhecidas. Sem homologação da TCL física.

Controle imutável [C23 R2 distribuída](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-23), compilada em [2dd8dd569](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/2dd8dd5699ff5ed7f3dd9b85ef04e98368ecb0b2). A integração começou em 3572fd7c6. A [C24 compilada](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/3e5788fae914596a718e0b497710c404c4ae31cb) usa a branch nuviotv-tv-p755. O [diff de desenvolvimento](https://github.com/maurotrindade77/NuvioTV-Plus-/compare/3572fd7c628fbd81b7833b984befd33277884e23...3e5788fae914596a718e0b497710c404c4ae31cb) inclui os testes. O [diff complementar](https://github.com/maurotrindade77/NuvioTV-Plus-/compare/3e5788fae914596a718e0b497710c404c4ae31cb...ff0b0a611c98c964bc2806de2870699622e7f8ea) inclui somente testes instrumentados, seus scripts, o workflow e protocolos. A árvore de produção, o Gradle, os binários e os testes JVM permaneceram idênticos. Não houve alteração no projeto Mobile.

## O que mudou

| Problema | C23 R2 | C24 | Oficial identificado |
|---|---|---|---|
| Buffer residual em VOD | Após o aviso, o acompanhamento pode terminar. Em 18–20,5 s havia 0/20 observações com o monitor ativo em cada modo. | O monitor permaneceu ativo em 20/20 observações em cada modo. Reavalia sem outro callback e protege recarga parcial. | Na beta.8 existe um caminho de busca para além da reserva. Comparação de código. |
| Espera prolongada | Sem a nova decisão na tela. | Aviso e escolha no controle remoto. Uma leitura lenta ainda pode voltar sozinha. | Sem comparação dinâmica de interface. |
| Ausência de rede | Espera sem indicação específica no caminho de recuperação estudado. | Mensagem cancelável e nova validação da rede e da intenção. | Sem ensaio de conectividade física no oficial. |
| 404 de segmento | Pode reabrir após erro fatal. | Preserva o coordenador. Não introduz retry extra nem salto. | Carregador beta.8 isolado também deixou passar os dois fatais transitórios no laboratório. |
| Mudança de janela | A posição relativa pode ser copiada para uma janela com outra origem. | Risco preservado e quantificado. | O ancestral e a beta.8 também copiam a posição. |
| Credenciais | Restrição por origem. | Preservada. | Em servidor artificial, Referer original foi reenviado a outra porta. |

A intervenção ativa está nos commits [leitura](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/dfa6c1e66), [supervisão](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/58394fe28), [rede](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/3b4c69fb7) e [decisão final](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/084e232c0). Sem troca do player, alteração de decoder, qualidade forçada, salto por duração fixa, mudança de DNS, compartilhamento de cabeçalhos privados ou aumento de buffer. O ganho demonstrado é de acompanhamento e controle do incidente. Não se comprovou melhora de CPU ou redução geral de reinícios.

## Casos de campo

**X-Men via Meteor e TorBox, C22.** A supervisão perdida foi reproduzida de forma independente. A perda não identifica o gatilho inicial. Os dois timeouts registrados precedem a falha DNS visível. As condições da fonte e o arquivo originais não foram reproduzidos.

**ESPN via BestCine, C22.** O primeiro quadro observado no histórico veio 2,318 s após a reabertura. Na série de laboratório no segmento 6, os 16 casos reabriram uma vez e voltaram a avançar. Não há prova de continuidade das cenas ou de retorno do som no canal original.

### SporTV via BestCine na C23 R2

A evidência nova da TCL P755 substitui a ausência de registro físico presumida no início. Na mesma sessão houve dois 404 de segmento separados por 66,641 s. Reservas de 14.637 e 14.636 ms. Os erros fatais 2004 seguiram 14.577 e 14.583 ms mais tarde, já sem reserva. A reabertura ocorreu 2.022 e 2.018 ms após os fatais. Os primeiros quadros vieram 6.687 e 6.448 ms depois dos fatais. A resposta HTTP e o esgotamento da mídia disponível são eventos distintos. A playlist continuou mudando. Não há comprovação de culpa da origem, da CDN, da rede doméstica ou do add-on.

Nos dois aplicativos Plus, copiar posição relativa entre janelas sintéticas resultou em destino até cerca de 96 s antes da cena correspondente no caso curto → longo. A beta.8 também copia essa posição no código. A repetição local de 750 ms eliminou dois reinícios transitórios em uma montagem, mas fez uma requisição após pausa e não resolveu a ausência persistente. Não foi ativada. Tampouco foram ativadas as mudanças de vínculo de vídeo, escolha de posição, cabeçalhos ou variante. A [seção técnica do incidente](C24/sporTV.md) reúne tempos, marcadores, alternativas, contraprovas e riscos por tentativa.

## Comparação e aprovação

- [Protocolo original](C24/protocolo.md), [adendo de campo](C24/sport-protocolo.md) e [protocolo de contraprovas](C24/atraso-protocolo.md).
- [Investigação do fork e do oficial](C24/investigacao.md), [matriz de rede](C24/parity.csv), [objetos Git](C24/objetos.csv) e [bibliotecas nativas](C24/nativas.csv).
- [Medições por cenário](C24/laboratorio.md), [retorno espontâneo](C24/lenta.csv), [diálogo](C24/escolha.csv), [reservas e tempos](C24/sport-falhas.csv), [posições](C24/sport-destinos.csv), [retornos visuais](C24/sport-retornos.csv) e [análise das janelas](C24/ancoras.csv).
- [Falhas e repetições](C24/falhas.md), [JVM](C24/jvm.csv), [instrumentação](C24/android.csv), [sessões extensas](C24/hd-resumo.csv), [paradas](C24/interrupcoes.csv), [navegação](C24/navegacao.csv) e [migração](C24/migracao.csv).
- [Execuções por SHA](C24/jobs.csv), [artefatos por digest](C24/artefatos.csv), [observações saneadas](C24/observacoes.csv.gz), [resultados dos métodos](C24/jvm-casos.csv.gz), [instruções de reprodução](C24/reproduzir.md) e [roteiro de TV](C24/roteiro-fisico.md).

### GitHub Actions

[Integração](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50624346540) com 46 trabalhos concluídos e 508 casos Android nos XML. O total de 556 casos XML inclui ainda calibração, repetição inicial, segmento fixo e espera. Os casos executados diretamente com am instrument têm evidência separada. Uma execução que termina com sucesso pode registrar um sintoma adverso. Não confundir aprovação das asserções com aprovação audiovisual.

[Segmento fixo](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50626029227) · [SporTV](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50628301082) · [Superfície](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50631358759) · [Espera](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50631830172) · [Erro tardio](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50632285574) · [Live pareada](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50633250350) · [Filme pareado](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50655043374) · [Trocas com dois erros](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50655137239) · [Relógio do Android](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50657822940).

O [build do Actions](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50625976221/attempts/2) passou na segunda execução. [XML do CI](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50625976221/artifacts/17378491874) com 4.050 casos FullDebug, um ignorado, e 523 selecionados FullRelease, todos aprovados. As quatro classes da C24 tiveram 4 + 1 + 12 + 3 casos em ambas, sem exclusão. As duas suítes locais completas da C24 descobriram 4.050 cada, com a mesma exclusão histórica por variante. O único [artefato sem assinatura](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50625976221/artifacts/17379015561) de verificação contém APK de 72.514.834 bytes, SHA-256 `dfe2c85cd7242d0b79159d193948d77513bb9fa3709abb97cfe9e79ae049cdb8`. Esse hash serve somente ao fluxo protegido de assinatura.

### Sinais adversos e limites

Na primeira comparação entre máquinas, a live de 62 minutos apresentou 12 descartes e uma tentativa no controle, 301 descartes e duas tentativas na candidata. Em pares na mesma máquina ocorreram dois erros 1002 por versão em uma e zero em outra. A contraprova de 404 tardio confirmou retorno ao ponto padrão, inclusive quando havia cenas anteriores ainda disponíveis. Risco de perda ou repetição continua presente em ambas. O filme original apresentou 13 e 12.062 descartes. A duração observada precisou ser estendida na C24. Esses dados não podem ser substituídos pelas melhores repetições.

Nos controles adicionais de 18 minutos houve apenas uma tentativa e zero paradas involuntárias por sessão. Na primeira máquina foram 2 / 3 descartes em C23 / C24 e na segunda 32 / 20. A piora de milhares de descartes do filme longo não se repetiu no trecho afetado dos dois novos pares. A segunda evidência adversa de áudio sem vídeo após reconstrução deixou de ocorrer com o relógio de interface normal do Android. Os ajustes experimentais de superfície foram descartados.

Os números do emulador descrevem o player e mídia sintética. A CPU, memória, qualidade no painel e A/V na TCL dependem do dispositivo, das opções efetivas e da fonte. Só os registros de campo fornecidos pelo usuário vêm da P755. Não houve teste com dados pessoais, aplicação de atualização na TV ou inspeção da versão oficial instalada. HDR10, HDR10+, Dolby Vision, MPV, tunneling, passthrough, multicanal, seleção de trilhas, sincronismo na saída, 4K, retorno do segundo plano e comportamento térmico prolongado continuam exigindo validação física.

## Atualização e distribuição

O [recibo](C24/recibo.json) inclui a revisão, as execuções, o manifesto, os dois hashes do APK anterior e da candidata e as 28 bibliotecas por pacote. A [tag da C24](https://github.com/maurotrindade77/NuvioTV-Plus-/tree/tcl-p755-candidato-24) aponta ao commit do build. O candidato usa FullRelease minificada, exclusivamente armeabi-v7a. O APK sem assinatura foi enviado ao [fluxo protegido](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50661294330) na referência tcl-signing-v3. O [artefato assinado](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50661294330/artifacts/17380515689) foi verificado antes do [envio ao rascunho](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50661400587). A cópia do rascunho e o download público foram idênticos byte a byte ao arquivo assinado.

| Verificação | Resultado |
|---|---|
| Pacote | com.nuvioplus.tv.tclp755 |
| Versão | 1.2.0-beta.4-tcl-c24, código 1109 sobre 1108 |
| Tamanho | 72.610.289 bytes |
| SHA-256 do download | `41987f937c0a43fae73c2daab6a6e9661255df5b48c3a61b3746e733430297e5` |
| SHA-256 do certificado | `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d` |
| Assinatura | Um assinante, V2 e V3 válidas, mesmo certificado da C23 R2 |
| Conteúdo | 1.100 entradas comparadas, 28 ELF32 ARM idênticos ao recibo anterior, SDK 24 a 36 como mínimo e alvo |

Instalar pelo fluxo normal sobre a C23 R2, usando **Atualizar**. Parar se o instalador exigir remoção ou limpeza. Não desinstalar nem apagar dados. A compatibilidade estática e a migração instrumentada foram verificadas separadamente. A instalação sobre os dados da TV pessoal ainda precisa de verificação física.
