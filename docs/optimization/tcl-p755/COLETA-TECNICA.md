# TCL P755 · coleta de identidade e ensaios técnicos

## Identidade em leitura

Use Python 3.9 ou mais recente, Android Platform Tools (`adb`) e Android SDK Build Tools recentes (`apksigner`). O desktop Windows pode usar `py -3`, macOS e Linux podem usar `python3`. Com as ferramentas já conectadas e autorizadas na TV, execute `adb devices -l` e copie a primeira coluna da TCL. `--adb` e `--apksigner` aceitam caminhos para as ferramentas; no Windows use o executável ou `.bat` do SDK.

A opção `--certificado` copia temporariamente o base APK e os splits do pacote selecionado, verifica o conjunto para o SDK real e registra hashes públicos no JSON. A cópia temporária é eliminada ao concluir. O JSON omite serial, caminhos remotos, nomes de contas e logs. A fonte de instalação, quando souber, pode ser informada em separado.

```sh
python3 coletar-tcl.py --serial SERIAL_DA_TCL --pacote com.nuviodebug.com --certificado --saida identidade-tcl.json
```

Escolha o pacote que corresponde à cópia a preservar. `com.nuviodebug.com` identifica FullDebug, `com.nuvio.tv` identifica FullRelease e `com.nuvio.tv.debug` identifica FullBenchmark. Se a versão de origem for desconhecida, use `adb -s SERIAL_DA_TCL shell pm path com.nuviodebug.com` e `adb -s SERIAL_DA_TCL shell pm path com.nuvio.tv` para localizar os candidatos. Se ambos estiverem instalados, colete um JSON para cada pacote e indique qual abre no ícone usado. Envie apenas os JSONs. Uma cópia de APK que já existia fora da TV serve como controle separado.

`--desempenho` adiciona uma leitura instantânea de memória e contadores acumulados de UI se o processo escolhido estiver aberto. PSS/RSS e Java/Native/Graphics se sobrepõem. Essas leituras isoladas não medem jank por jornada, CPU contínua ou vazamento. `ro.config.low_ram` é a propriedade do firmware, e os limites Dalvik são os declarados pelo sistema. Confirme os valores efetivamente usados pelo processo no ensaio apropriado. As taxas listadas vêm dos modos reportados pelo display, que podem incluir modos inativos. Registre decoder, ABI efetiva, temperaturas, rede e modo de saída no ensaio; os dados omitidos ficam pendentes.

## Instrumentação e benchmark em instalação dedicada

Esta seção exige ambiente de ensaio autorizado. O APK instrumentado FullDebug mira `com.nuviodebug.com`. Confira o APK alvo, o certificado e as condições de instrumentação antes de preparar as instalações. Use o runtime de teste isolado para instalar os pares compatíveis. Com os APKs já preparados, rode:

```sh
adb -s SERIAL_DE_TESTE shell am instrument -w -e class 'com.nuvio.tv.ui.util.HeroRuntimeLocaleTest,com.nuvio.tv.core.player.OverridePlaybackLooperTest,com.nuvio.tv.ui.screens.player.VodCacheIndexContractTest,com.nuvio.tv.ui.screens.settings.AboutWithoutAppUpdaterTest' com.nuviodebug.com.test/androidx.test.runner.AndroidJUnitRunner
```

O FullBenchmark tem alvo `com.nuvio.tv.debug`. Use o módulo `baselineprofile`, `NuvioStartupBenchmark` e `NuvioFrameMetricsBenchmark`, confira antes o alvo e o runner com `adb -s SERIAL_DE_TESTE shell pm list instrumentation`. O módulo exige API 28 ou superior. Em ensaio autorizado, com instalação de teste e configuração recuperável, passe `androidx.benchmark.targetPackageName=com.nuvio.tv.debug` e selecione os testes do módulo. Compare com e sem perfil de acordo com o protocolo, respeitando `BaselineProfileMode.Require`. Registre a presença e aplicação efetiva do perfil. Os benchmarks podem recompilar o alvo e modificar estado, incluindo o locale. Confirme a restauração do locale. `degradedAllowed=player` exclui a prova de reprodução real.

Para confirmar o contrato de reflexão, rode reprodução real no APK minificado com a função de override habilitada no caminho correspondente. Registre sessão, solicitado/agendado/aplicado e restauração sob falha ou troca de fonte. Correlacione decoder e primeiro frame observado. `OverridePlaybackLooperTest` usa proxy; serve para despacho e conclusão, com o contrato no Exo real testado separadamente.

## Protocolo físico

- Calibre com A/A. Faça AB/BA com compilação, assinatura de ensaio, pacote, engine, codec, conteúdo, rede e cache equivalentes. Planeje cinco preparações, 20 pares curtos e dez ciclos Home → vídeo → seek → Home. Fixe a regra de paridade após medir a variação e antes de selecionar resultados.
- Faça um trecho comparável de pelo menos 20 minutos e um soak separado de 60 a 120 minutos. Colete time to first draw, interface utilizável, resposta ao D-pad, primeiro frame real, frame times/jank, CPU, memória, buffers, frames descartados, rebuffer, seek e temperatura.
- Registre contagem, mediana e dispersão, série temporal quando disponível, condições da rede, arquivo exato e tipo de cache. Diferencie indisponível, inaplicável e falha. Sem assinaturas compatíveis, meça o candidato sozinho no ensaio autorizado e registre a ausência de comparação relativa.
- Mantenha A04/A06 em observação. Só ajuste budgets, filas ou concorrência se as séries isolarem pressão ou saturação com efeito no player. Confirme continuidade e qualidade no mesmo cenário.
