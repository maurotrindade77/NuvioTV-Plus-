# Ensaio de renovação com redirecionamentos

O teste [PlaylistReplayTest.kt](PlaylistReplayTest.kt) usa o controlador e a política de redirecionamento da revisão da C35. O servidor local atende 14 sequências de três requisições. Cada sequência contém um 307 e um 302. As duas primeiras terminam em playlists HTTP 200 com dez segmentos de 15 segundos e sequências iniciais 1318 e 1319. As doze seguintes terminam em 404.

O cliente usa OkHttp e o analisador de playlists do Media3. A entrada no controlador é uma exceção construída com o status verificado. O player, a conectividade Android e o retorno do add-on são simulados. O teste controla o relógio das corrotinas e verifica os comandos emitidos. O tempo virtual de cada linha em [replay.txt](replay.txt) indica até quando o teste observou o controlador. Ele não mede velocidade de decodificação nem duração de tela preta.

Para repetir em uma cópia de trabalho da C35 configurada para compilar o FullDebug, coloque o teste temporariamente junto dos testes JVM. Ele usa as mesmas dependências do projeto e a classe de suporte de PlaybackSourceRenewalControllerTest.

```bash
set -eu
destino=app/src/test/java/com/nuvio/tv/ui/screens/player/PlaylistReplayTest.kt
test ! -e "$destino"
cp docs/optimization/tcl-p755/C35/lab/PlaylistReplayTest.kt "$destino"
trap 'rm -f "$destino"' EXIT
./gradlew --max-workers=2 -PtclUnsignedRelease=true :app:testFullDebugUnitTest --tests '*PlaylistReplayTest'
```

Em `replay.txt`, `switches` conta chamadas ao método do controlador que prepara uma fonte, inclusive a renovação equivalente. Nos casos `sameSource` e `lateReply`, uma chamada indica que o controlador aplicou o novo endereço da mesma fonte. O caso de alternativa automática é exercitado separadamente em `C35PlaybackTest`.

O ensaio independente foi executado em Linux com Kotlin 2.3.0, JVM 17 e JUnit 4.13.2 sobre as classes modificadas e as dependências de teste locais. A suíte versionada no código do aplicativo é C35PlaybackTest. Ela também verifica a segunda rejeição de playlist, o veto a candidatos ambíguos e a ordem de escolha. Esse ensaio adicional fica separado da contagem do GitHub Actions.

| Cenário | Resultado esperado |
|---|---|
| advance, exit, pause, replace, network, manualDelay, retryHeader | Nenhuma consulta antecipada. Nenhuma troca. |
| rejectedLookup | O 429 do add-on impede a reabertura durante o prazo do servidor. |
| changedAfter | Uma troca de rede invalida a resposta já recebida. O item existente é preparado novamente. |
| lateReply | A consulta já iniciada termina depois da falha do player. Uma só consulta e uma renovação equivalente. |
| noMatch | Ainda que exista uma opção diferente, a primeira recuperação reabre a original. |
| sameSource | A resposta pronta é consumida na falha do player, sem acionar uma segunda consulta. |

## Isolamento dos servidores de teste

Na segunda execução da compilação, o teste preexistente `C33OriginTest.firstCatalog` esperava 200 na origem B e recebeu 429. O código de proteção dos add-ons e o teste estão inalterados desde a C34. As origens no processo são identificadas por esquema, host e porta. O limite continua válido mesmo depois de encerrar o cliente que o recebeu.

O ensaio separado [OriginIsolationTest.kt](OriginIsolationTest.kt) fecha o servidor A após um 429 com Retry-After de 60 s. Outro cliente consulta uma instância nova na mesma porta e mais uma em outra porta. Para repetir, use o procedimento acima, com destino em `ui/screens/search/OriginIsolationTest.kt`, o arquivo correspondente e o filtro `--tests '*OriginIsolationTest'`. O ensaio requer que o sistema permita reutilizar a porta local depois de fechar a conexão.

| Porta de destino | Resposta | Pedidos no novo servidor |
|---|---|---|
| Mesma porta | 429 local | 0 |
| Porta diferente | 200 | 1 |

Os três casos originais da C33 também passaram localmente. Uma porta efêmera reaproveitada explica o sintoma em laboratório. O log do runner não identifica as portas e a causa daquela execução permanece incerta. Para isolar a suíte sem relaxar o limite no aplicativo, uma opção futura é reservar todas as portas dos pares de teste simultaneamente antes da primeira chamada.
