# NuvioTV Plus · investigação para a C39

**TCL P755 · Base C38 (1123)**
Branch `nuviotv-tv-p755` em `95ca9bba1`. O APK publicado corresponde a `205a830a2`. O ajuste de prontidão do emulador entrou depois, em `6cdcd2a51`. Este estudo não altera o APK, o perfil, os buffers, o DNS ou a recuperação de fontes.

## Decisão recomendada

**Priorizar a proteção contra perda de cena na volta.** Na bancada havia conteúdo suficiente para tocar a cena correta em B → A, mas o player pediu outros segmentos. Um comparador experimental localizou o ponto com os arquivos completos. O próximo teste precisa demonstrar que conseguimos obter a prova antes de mostrar vídeo ou tocar áudio, dentro do orçamento de rede.

**Na ida, informar o risco antes de largar uma fonte saudável.** Nas 12 trocas problemáticas, mesmo um localizador perfeito não poderia colocar o espectador na mesma cena imediatamente com a margem da C38. Uma opção de troca manual com confirmação prévia permite continuar na fonte atual. Não aplicar a pausa de confirmação à recuperação automática.

**Manter a espera da fila no laboratório e medir a inicialização.** Os dois processos que encerraram já haviam gasto mais de 17 s entre a vinculação pelo sistema e a entrada em `attachBaseContext`. A causa do ANR e a biblioteca da falha nativa continuam indeterminadas.

## Como conferir na TV

Em ESPN ou SporTV, anotar o canal e o relógio do jogo ou uma fala identificável. Separar o tempo da tela parada do tempo de programa repetido ou perdido. Registrar 01 → 03 e 03 → 01 isoladamente, depois uma ida e volta. Se possível, repetir com atraso manual. Anotar se a troca veio do menu, do botão de retorno ou de recuperação automática.

Guardar os pares de linhas `SOURCE HLS` e `SOURCE` da mesma sessão, com origem e destino, modo, fase, decisão, motivo, `defaultMs` se presente, `selectedTailMs` e buffer. Omitir endereço, token e credenciais. A e B são nomes do gerador. Não sabemos se correspondem às fontes 01 e 03 da TV.

| Sinal | Interpretação para decidir a próxima investigação |
|---|---|
| DEFAULT com LIVE_UNMATCHED ou NO_PLAYLIST | Não houve prova aproveitável na decisão. Conferir as duas janelas e o ponto padrão. |
| DEFAULT com SHORT_TAIL | A margem barrou o ponto avaliado. A margem registrada pode ser a do ponto padrão selecionado. |
| VERIFIED com mudança de cena | Conferir manifesto aplicado, posição de busca, primeiro áudio e primeiro quadro. Esse resultado contraria a hipótese de simples retorno ao padrão. |
| PRIOR_BOUNDARY ou USER_DELAY | Verificar separadamente a última fronteira conhecida e a intenção de atraso. Nenhuma das duas confirma a cena exata. |

## Ida · origem do recuo

Recalculei os [94 registros](C38/validacao/cenas.csv) dos artefatos originais. O arquivo coincidiu byte a byte com o publicado. Nos 36 comandos pareados da C38, houve 12 confirmações com trecho comum e 12 com atraso deliberado. Os 12 casos `joint-healthy` restantes tiveram **zero GETs com falha**. O primeiro marcador visual depois do avanço de áudio e vídeo recuou entre 41,311 e 42,413 s, com mediana de **42,011 s**. A espera mediana até o avanço conjunto foi de **1,475 s**.

O [gerador](../../../app/src/androidTest/java/com/nuvio/tv/ui/screens/player/C24SportTest.kt) usa segmentos de 3,003 s em A e concatena cinco por bloco de 15,015 s em B. As janelas medem 60,060 e 150,150 s. Conferi no AAR local `app/libs/lib-exoplayer-hls-release.aar` os métodos `getTargetLiveOffsetUs` e `getLiveWindowDefaultStartPositionUs`. Sem indicação especial, o mecanismo usa três durações-alvo e alinha ao início de segmento precedente. O próprio log confirma 45,045 s de margem padrão em B e 9,009 s em A. Outros manifestos podem definir valores diferentes.

| No relógio sintético das 12 idas | Mediana |
|---|---:|
| Mídia publicada após a cena em B | 2,741 s |
| Margem de B no ponto padrão | 45,045 s |
| Diferença teórica no comando, 2,741 − 45,045 | −42,304 s |
| Deslocamento visual medido | −42,011 s |
| Ponto mais adiantado compatível com a margem, relativo à cena | −28,759 s |
| Copiar a posição relativa de A | −96,096 s |

O marcador visual é amostrado depois da retomada, o que explica por que a medida não precisa coincidir com a conta no comando. A margem de 31,5 s é a regra interna de duas durações-alvo de 15 s mais 1,5 s. **Aumentar o buffer local não publica o próximo bloco.** O último ponto admissível era 178,710 s no programa. A primeira carga observada de A começava em 201,201 s. Nem o limite de −28,759 s representa uma cena anterior que já poderíamos comprovar.

Há barreiras independentes à identificação. O cenário histórico contém `alt` em `healthy` e anuncia duas variantes. [repairSegment](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsSegmentRepair.kt) exige uma. O bloco 65–69 começa antes das partes conhecidas de A, de 67 em diante. [HlsLiveOverlap](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsLiveOverlap.kt) exige contexto completo no modo passivo. Mesmo se ambos os obstáculos desaparecessem, sobrariam apenas 2,320 a 3,100 s. O CSV indica ausência de ação de alinhamento registrada. Não permite reconstruir o motivo interno exato de cada recusa.

## Por que aguardar não resolve os dois sentidos

A primeira atualização de B veio em mediana 8,131 s depois do comando. Com a cena congelada, uma publicação de 15,015 s ainda seria insuficiente nas 12 idas. Duas bastariam geometricamente. Nos percursos longos C38, usei os instantes em que a nova playlist foi aplicada. A coluna móvel simula A continuando a 1×, sem travar.

| Percurso | Atualização | Tempo desde a troca | Margem da cena fixa | Margem da cena móvel |
|---|---:|---:|---:|---:|
| Ida isolada | 1ª | 7,934 s | 17,971 s | 10,037 s |
| Ida isolada | 2ª | 22,977 s | 32,986 s | 10,009 s |
| Ida antes da volta | 1ª | 7,771 s | 17,974 s | 10,203 s |
| Ida antes da volta | 2ª | 22,819 s | 32,989 s | 10,170 s |

Congelar o programa custaria cerca de 23 s antes mesmo de confirmar a equivalência. Com A avançando, a diferença continua grande. O [estudo da C28](INVESTIGACAO-TCL-P755-C28.md) já encontrou espera em duas de duas tentativas forçadas perto da borda. Descarto compensar 42 s, diminuir a proteção global ou buscar depois de exibir outra cena.

## Volta · teste com os bytes da mídia

| C38 | B → A isolada | A → B → A, segunda troca |
|---|---:|---:|
| Avanço visual | +36,230 s | +44,016 s |
| Espera de áudio e vídeo | 0,752 s | 1,018 s |
| Posição correta na janela de A | 15,280 s | 7,035 s |
| Margem nesse ponto, mínimo de 7,500 s | 44,780 s | 53,025 s |
| Segmentos do bloco de B que contém a cena | 55–59 | 75–79 |
| Segmentos de A pedidos até o avanço conjunto | 69–71 | 92–94 |

A C38 agrupa várias partes pequenas já lidas da origem para conferir um corpo maior no destino. O sentido inverso requer comparar um bloco anterior com **vários corpos menores**. Na volta isolada, o primeiro bloco de B também carece de vizinho anterior para a captura passiva. [HlsSourceHandoff](../../../app/src/main/java/com/nuvio/tv/ui/screens/player/HlsSourceHandoff.kt) não considera o número de sequência uma identidade entre provedores. A opção de retorno recupera a fonte. A janela ao vivo pode ter avançado.

Reconstruí o bloco original conforme o gerador e passei ao comparador somente seu SHA-256, a posição interna e os bytes da janela aplicada. A função procura um único grupo de cinco segmentos contíguos com o mesmo resumo, recompõe a posição e verifica a margem. A referência absoluta do gerador só avalia o resultado. Nos comandos em que a posição mudou entre amostragem e solicitação, corrigi a referência por 34 ms na C32 e 10 ms na C35. A C37 isolada mostra por que usar o manifesto efetivo, que já começava no segmento 53 em vez do 52 previsto.

**16 de 16 posições reconstruídas offline**, com dois retornos por candidata da C32 à C38 e dois do controle C37 da rodada C38. São apenas dois blocos distintos, ambos do mesmo gerador. A comparação recusou alteração de um byte, truncamento, duplicação, perda do grupo e margem de 7.499 ms. Aceitou o limite de 7.500 ms. Preservar apenas a distância ao fim teria acertado quatro posições e avançado nas outras doze por 6,006 a 15,015 s.

Nenhum pedido natural do destino até a retomada cobria o grupo necessário nos 16 casos. O protótipo examina cerca de 5 MB de arquivos locais por janela para comparar um grupo de aproximadamente 1,26 MB. Um GET no log também não garante leitura completa. **Não há prova de que o player conseguiria o mesmo resultado com o tráfego atual.** Recodificação, criptografia, cortes ou publicidade diferentes podem impedir completamente a comparação.

## Reinício · o que ocorreu antes de cada saída

Reanalisei 14 tentativas em Android TV API 36 x86_64 FullDebug, preservando as duas falhas originais. As seis combinações passaram após repetir as duas com falha. As seis tentativas adicionais com fila ociosa passaram. Os JSONs de sucesso das duas matrizes coincidem com os da C38. Instalação, atualização e reabertura já tinham passado nas tentativas que falharam.

| Marco | BLOCK, DNS desligado | BLOCK, DNS ligado |
|---|---:|---:|
| PID da instrumentação | 2439 | 2608 |
| START até am_proc_bound | 1,966 s | 1,655 s |
| am_proc_bound até ATTACH | **17,612 s** | **17,964 s** |
| ATTACH até LISTENER | 0,694 s | 0,127 s |
| LISTENER até am_anr | 7,023 s | 5,965 s |
| START até am_anr | 27,295 s | 25,711 s |
| am_anr até morte | 1,450 s | 5,870 s |
| Motivo final do Android | ANR | CRASH_NATIVE |

Nos 12 sucessos, o maior intervalo entre vinculação e ATTACH foi 12,163 s. Nas seis execuções com fila ociosa houve um APP anterior em outro PID. A espera variou de 9,295 a 18,773 s. Mesmo com ela, ASK com DNS ligado levou 14,673 s até ATTACH e passou. O tempo adicional, uma possível inicialização anterior do pacote e a carga do executor variaram juntos. A amostra não isola o efeito da fila.

**Hipótese principal a testar** — atraso na inicialização instrumentada. No [Android 16 de referência](https://android.googlesource.com/platform/frameworks/base/+/android-16.0.0_r1/services/core/java/com/android/server/am/ActivityManagerService.java#4786), o prazo de vinculação é 15 s vezes o multiplicador de hardware, com extensão limitada pelo tempo aguardando CPU. O sistema pode emitir “failed to complete startup”. O evento de vinculação precede o agendamento do prazo. Os tempos sozinhos não identificam esse ANR. O motivo textual foi descartado na primeira rodada.

[ATTACH](../../../app/src/main/java/com/nuvio/tv/NuvioApplication.kt) precede a inicialização explícita de AppDns. O atraso maior já ocorreu nesse ponto. [ActivityThread](https://android.googlesource.com/platform/frameworks/base/+/android-16.0.0_r1/core/java/android/app/ActivityThread.java#7790) instala provedores e chama a instrumentação antes de chamar a aplicação. LISTENER marca a construção do ouvinte. APP fica depois de MemoryBudget e de `super.onCreate()` com Hilt. A ausência de APP deixa em aberto a instrumentação e o começo de `onCreate`. Nenhum TEST foi anunciado. O receptor de boot agenda sincronização de canais, mas os arquivos não comprovam que ele causou contenção. A C35 e a C37 também documentaram saída antes do teste em ASK, sem classificação conclusiva.

No PID 2608, `am_crash` foi registrado com campo de PID zero. O [emissor do Android](https://android.googlesource.com/platform/frameworks/base/+/android-16.0.0_r1/services/core/java/com/android/server/am/ActivityManagerService.java#9342) usa informações do chamador. O motivo final vem de `ApplicationExitInfo`, sem atribuir esse evento ao PID. Os dois arquivos de pilha Java estavam vazios. O script consultava AndroidRuntime, enquanto o relatório nativo costuma vir de DEBUG. Não há sinal nem pilha conclusiva preservados. A sequência temporal não prova que o ANR provocou a falha nativa. Não há evidência para culpar DNS, falta de memória, decodificador ou a TCL ARM32.

## O que ficou preparado para a C39

1. **Laboratório de reinício.** Ampliei [restart.py](../../../scripts/c17/restart.py) para guardar categorias de ANR, eventual extensão do prazo de inicialização, multiplicador explícito do sistema e, em caso de falha com relatório nativo único, sinal, código e até oito módulos filtrados. A identificação exige boot, intervalo, pacote e PID coerentes. O coletor não salva log bruto, endereços, mensagens de abort ou caminhos. O motivo final permanece separado. Os [dez testes locais](../../../scripts/c17/test_restart.py) passaram. A saída antiga não contém os campos que faltavam. Este ambiente não tinha ADB, emulador nem KVM para validar a coleta no Android.
2. **Ensaio de retorno.** Instrumentar primeiro a observação passiva, sem pedidos extras. Medir se a prova está completa antes de READY. Somente em bancada, comparar com uma busca limitada a um grupo candidato, contando bytes, GETs, tempo até áudio e vídeo, descartes e pausas. Usar distância ao fim apenas para propor candidatos. Exigir evidência independente de unicidade e revalidar a janela. Se o grupo expirar, se houver outra correspondência possível ou se o usuário mudar de comando, desistir. Um único grupo isolado não demonstra unicidade no restante da janela.
3. **Proteção manual.** Antes de abandonar uma fonte saudável, testar uma opção de permanência se não houver garantia de continuidade. Manter o ponto padrão e a oferta de retorno se o usuário preferir trocar. Registrar separadamente falta de prova, margem insuficiente, primeira variante incompatível e prova tardia. Preservar atraso voluntário, prioridade de recuperação da própria fonte e regras de consentimento.
4. **Critério de avanço.** Repetir nos dois sentidos, com uma e duas variantes, janelas que deslizam, descontinuidade, duplicação e recodificação. Exigir zero confirmações falsas nos controles negativos, manter os 24 controles positivos e comparar deslocamento com espera separadamente. Para reinício, alternar em AVDs novos espera da fila e espera de igual duração, com o mesmo APK e as seis combinações. Contar primeiras tentativas e repetições separadamente. Se houver ANR de inicialização, separar entrada de `onCreate`, fim de MemoryBudget e retorno de Hilt em uma compilação de diagnóstico. Para falha nativa, exigir sinal e pilha do mesmo processo antes de mudar bibliotecas.

## Reprodução e evidências

[Resumo da ida](C39/investigacao/cenas.json) · [16 retornos](C39/investigacao/retornos.csv) · [14 reinícios](C39/investigacao/reinicios.csv) · [Artefatos C38](C39/investigacao/artefatos.tsv) · [Analisador](C39/investigacao/investigar.py) · [Relatório C38](RELATORIO-TCL-P755-C38.md)

Use Python 3.11 ou posterior, com as asserções habilitadas. Os 23 ZIPs da C38 e os seis históricos ficam sujeitos à retenção do GitHub. O analisador valida os hashes dos 29 arquivos e da mídia. Os controles históricos usam o último run de cada candidata. Os comandos de leitura abaixo requerem acesso ao repositório pelo GitHub CLI.

```bash
set -euo pipefail
base=docs/optimization/tcl-p755
v=$base/C39/investigacao
dir=$(mktemp -d)
{
    tail -n +2 "$v/artefatos.tsv" | cut -f2
    for n in {32..37}; do
        awk '$3=="tcl-repair-C-long" {print $1,$2}' \
            "$base/C$n/validacao/artefatos.tsv" | sort -rn | sed -n '1s/.* //p'
    done
} | while read -r id; do
    gh api "repos/maurotrindade77/NuvioTV-Plus-/actions/artifacts/$id/zip" > "$dir/$id.zip"
done
python3 -B "$v/investigar.py" "$dir"
python3 -B scripts/c17/test_restart.py
```
