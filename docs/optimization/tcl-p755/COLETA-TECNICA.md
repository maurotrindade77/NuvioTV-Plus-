# TCL P755 · coleta de identidade e ensaios técnicos

## Identidade em leitura

Use Python 3.9 ou mais recente, Android Platform Tools (`adb`) e Android SDK Build Tools recentes (`apksigner`). Confira `adb version`, `java -version` e `apksigner version`. No Windows, confira também `py -3 --version`. No Linux e no macOS, use `python3 --version`. `--adb` e `--apksigner` aceitam caminhos para as ferramentas. O `apksigner` do SDK pode ser um arquivo `.bat` no Windows.

Com o ADB já autorizado, execute `adb devices -l` e copie a primeira coluna da TCL. Escolha o pacote que corresponde à cópia em uso. `com.nuviodebug.com` identifica FullDebug, `com.nuvio.tv` identifica FullRelease e `com.nuvio.tv.debug` identifica FullBenchmark. Se houver dúvida, consulte `adb -s SERIAL_DA_TCL shell pm list packages nuvio` e compare os ícones com a versão que você usa. Se houver duas candidatas, colete um JSON com nome novo para cada pacote e indique qual você abre. Troque `SERIAL_DA_TCL` e `PACOTE_ESCOLHIDO` antes de executar.

```sh
python3 coletar-tcl.py --serial SERIAL_DA_TCL --pacote PACOTE_ESCOLHIDO --certificado --saida identidade-tcl-01c-r2.json
```

No PowerShell, na pasta onde baixou o coletor, use:

```powershell
py -3 .\coletar-tcl.py --serial SERIAL_DA_TCL --pacote PACOTE_ESCOLHIDO --certificado --saida identidade-tcl-01c-r2.json
```

`--certificado` copia temporariamente o APK base e os splits do pacote selecionado. O `apksigner` verifica **cada APK individualmente** para a API da TV. A comparação dos manifestos dos splits e de sua coerência como conjunto permanece uma verificação separada. Envie apenas o JSON. O serial, os caminhos remotos e os dados de conta ficam fora do JSON, e as cópias dos APKs são temporárias. Uma cópia antiga de APK fora da TV pode servir como controle separado.

O histórico de assinatura informa se foi encontrado, se a ausência foi confirmada por verificação integral com o `apksigner` ou se a consulta ficou indisponível. Uma falha no histórico preserva o certificado atual já verificado. Se a estratégia exigir rotação, será preciso conferir também as capacidades da lineage e a versão Android real. O JSON registra causas de consultas indisponíveis sem copiar a saída bruta. Um erro em leitura de display ou desempenho preserva a identidade, e uma falha no certificado marca a assinatura como pendente. Se o dispositivo, a API ou a identidade do pacote não puderem ser confirmados, o comando termina com erro. Os contratos foram testados com ADB e `apksigner` simulados no ambiente Linux. A execução física e a execução nativa em Windows/macOS ainda estão pendentes.

`--desempenho` adiciona uma leitura instantânea de memória e contadores acumulados de UI se o processo escolhido estiver aberto. PSS/RSS e Java/Native/Graphics se sobrepõem. Essas leituras isoladas não medem jank por jornada, CPU contínua ou vazamento. `ro.config.low_ram` é a propriedade do firmware, e os limites Dalvik são os declarados pelo sistema. Confirme os valores efetivamente usados pelo processo no ensaio apropriado. As taxas listadas vêm dos modos reportados pelo display, que podem incluir modos inativos. Registre decoder, ABI efetiva, temperaturas, rede e modo de saída no ensaio; os dados omitidos ficam pendentes.

## Instrumentação e benchmark em instalação dedicada

Esta seção exige ambiente de ensaio autorizado. O APK instrumentado FullDebug mira `com.nuviodebug.com`. Confira o APK alvo, o certificado e as condições de instrumentação antes de preparar as instalações. Use o runtime de teste isolado para instalar os pares compatíveis. Com os APKs já preparados, rode:

```sh
adb -s SERIAL_DE_TESTE shell am instrument -w -e class 'com.nuvio.tv.ui.util.HeroRuntimeLocaleTest,com.nuvio.tv.core.player.OverridePlaybackLooperTest,com.nuvio.tv.ui.screens.player.VodCacheIndexContractTest,com.nuvio.tv.ui.screens.settings.AboutWithoutAppUpdaterTest' com.nuviodebug.com.test/androidx.test.runner.AndroidJUnitRunner
```

O FullBenchmark tem alvo `com.nuvio.tv.debug`. Use o módulo `baselineprofile`, `NuvioStartupBenchmark` e `NuvioFrameMetricsBenchmark`. Confira o alvo e o runner com `adb -s SERIAL_DE_TESTE shell pm list instrumentation`. O módulo exige API 28 ou superior. Em ensaio autorizado, com instalação de teste e configuração recuperável, passe `androidx.benchmark.targetPackageName=com.nuvio.tv.debug` e selecione os testes do módulo. O pacote é verificado antes das escritas de idioma e das ações do benchmark. Compare com e sem perfil respeitando `BaselineProfileMode.Require`. Registre a presença e aplicação do perfil. Os benchmarks podem recompilar o alvo e modificar estado, incluindo o locale. `degradedAllowed=player` exclui a prova de reprodução real.

### Recuperação do idioma no aparelho de ensaio

O runner registra, antes de qualquer escrita, o usuário Android e os estados separados de `persist.sys.locale` e `system_locales`. Preserve esse registro durante o ensaio autorizado. Uma interrupção abrupta, como encerrar o runner à força, pode impedir o bloco de restauração. Nesse caso, no **mesmo aparelho de ensaio**, recupere a propriedade e a configuração de acordo com o registro. A propriedade vazia merece o valor vazio, e a configuração ausente requer a operação `delete` para o usuário registrado. Confirme os valores lidos após recuperar. Se a ferramenta não tiver capacidade para restaurar os estados, interrompa a rodada. Alternativamente, recupere o ambiente descartável a partir do snapshot de ensaio.

```sh
adb -s SERIAL_DE_TESTE shell "setprop persist.sys.locale 'VALOR_ORIGINAL_DA_PROPRIEDADE'"
adb -s SERIAL_DE_TESTE shell "settings --user USUARIO_REGISTRADO put system system_locales 'VALOR_ORIGINAL_DA_CONFIGURACAO'"
# Use a linha seguinte no lugar de put somente se o registro indicar <absent>.
adb -s SERIAL_DE_TESTE shell settings --user USUARIO_REGISTRADO delete system system_locales
adb -s SERIAL_DE_TESTE shell getprop persist.sys.locale
adb -s SERIAL_DE_TESTE shell settings --user USUARIO_REGISTRADO list system
```

Para confirmar o contrato de reflexão, rode reprodução real no APK minificado com a função de override habilitada no caminho correspondente. Registre sessão, solicitado/agendado/aplicado e restauração sob falha ou troca de fonte. Correlacione decoder e primeiro frame observado. `OverridePlaybackLooperTest` usa proxy; serve para despacho e conclusão, com o contrato no Exo real testado separadamente.

## Protocolo físico

- Calibre com A/A. Faça AB/BA com compilação, assinatura de ensaio, pacote, engine, codec, conteúdo, rede e cache equivalentes. Planeje cinco preparações, 20 pares curtos e dez ciclos Home → vídeo → seek → Home. Fixe a regra de paridade após medir a variação e antes de selecionar resultados.
- Faça um trecho comparável de pelo menos 20 minutos e um soak separado de 60 a 120 minutos. Colete time to first draw, interface utilizável, resposta ao D-pad, primeiro frame real, frame times/jank, CPU, memória, buffers, frames descartados, rebuffer, seek e temperatura.
- Registre contagem, mediana e dispersão, série temporal quando disponível, condições da rede, arquivo exato e tipo de cache. Diferencie indisponível, inaplicável e falha. Sem assinaturas compatíveis, meça o candidato sozinho no ensaio autorizado e registre a ausência de comparação relativa.
- Mantenha A04/A06 em observação. Só ajuste budgets, filas ou concorrência se as séries isolarem pressão ou saturação com efeito no player. Confirme continuidade e qualidade no mesmo cenário.
