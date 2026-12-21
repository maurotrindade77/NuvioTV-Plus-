# NuvioTV Plus para TCL P755 · Candidato 28

[Baixar o APK ARM32](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-28/NuvioTV-Plus-TCL-P755-Candidato-28.apk) · [Pré-release](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-28) · [Recibo do APK](C28/validacao/apk.json) · [Recibo dos testes](C28/validacao/testes.json)

## Instalação e reteste

Instale o APK avulso como atualização da C27 publicada. Mantenha os dados do aplicativo. Se a instalação for recusada, preserve a versão instalada e registre o erro. A tag aponta para a revisão efetivamente compilada. As alterações posteriores na branch abrangem o laboratório e a documentação.

| Propriedade | Resultado |
|---|---|
| Revisão da C28 | [`d974cacde`](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/d974cacde72e384437e1ef0e931bf76bc150441a) |
| Pacote e versão | `com.nuvioplus.tv.tclp755` · `1.2.0-beta.4-tcl-c28` · 1112 → 1113 |
| Distribuição | FullRelease minificado, SDK mínimo 24, alvo 36, um APK de 72.655.345 bytes |
| ABI | Somente `armeabi-v7a`, 28 bibliotecas ELF32 ARM idênticas às da C27 |
| Certificado SHA-256 | `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d` · um assinante, esquemas v2 e v3 verificados |
| SHA-256 do APK público | `b359dc5e7e085881002ab89d9fa341e0b21980a4e53de4f96ee66913e6dc09b9` |

### Como registrar um incidente na TV

1. Mantenha o registro de incidentes e a medição de consumo ativos. Reproduza o canal ou vídeo. O novo log registra as sessões da C28 a partir da atualização.
2. Quando notar uma interrupção, selecione **Marcar problema**. Confira a confirmação e, quando possível, aguarde mais 30 segundos para incluir a retomada.
3. Abra **Ajustes → Reprodução → Log avançado de reprodução** no mesmo perfil. Mantenha os nomes ocultos. Fotografe o resumo, os eventos, a rede, a saída e o contexto. Preserve o cabeçalho de cada página. [Exemplo de resumo](C28/log/c28-1080-summary.png) · [Exemplo de marcações](C28/log/c28-720-marks.png).
4. Informe se houve pausa, repetição, mudança de fonte ou salto manual e se o som continuou. Uma foto sem o trecho do incidente pode omitir uma troca ou resposta HTTP anterior.

## Mudanças e limites

O registro local organiza até cinco sessões por perfil em sete dias, limitado a 256 KiB. Cada sessão guarda até oito tentativas detalhadas, 96 eventos e 128 amostras. O painel indica cortes e dados parciais. Usa as informações do player, as respostas HTTP e a amostragem existente sem criar sondagens de rede. A correção do gravador permite que a primeira marca após o encerramento da janela anterior inicie um novo incidente, inclusive aos 30.001 ms. O contexto de até 30 segundos de cada lado depende das amostras disponíveis.

A observação na TV motivou registrar a reserva e as cargas pendentes durante uma espera. Não havia evidência suficiente para atribuí-la a DNS, HTTP 404 ou troca de fonte. A C28 mantém a estratégia da C27 para buscar segmentos e alinhar fontes. Os [114 ensaios locais em 32 cenários](C28/CONTINUIDADE.md) deixaram dúvidas sobre a continuidade visual. Não foram ativados saltos automáticos, tentativas adicionais ou ajustes experimentais de posição. Um trecho permanentemente ausente ainda pode provocar reabertura. A repetição de cerca de 42 segundos continua em investigação para fontes sem uma referência temporal comum.

## Evidências e decisões

| Validação | Resultado e alcance |
|---|---|
| [Regressão anterior](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50873991429) | 84 execuções aprovadas com FullDebug no Android TV emulado, API 36. Entre `263e62cfc` e o build mudou apenas a documentação. O [registro anterior](C28/CONTINUIDADE.md) inclui as tentativas reprovadas e as correções dos ensaios. |
| [Build e testes da candidata](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50885395788) | 4.106 aprovações FullDebug, 580 FullRelease dirigidas, nenhuma falha. Sete testes novos do log por variante. Um teste ignorado em Debug, `com.nuvio.tv.core.player.FrameRateUtilsAfrTest.live test real extensionless debrid MP4 URL detects frame rate`, por depender de credenciais externas. Os mesmos métodos em variantes distintas não são casos únicos. Verificação da configuração pública de login e do TMDB no APK minificado. |
| [Primeira matriz de atualização](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50885438602) | As seis tarefas falharam ao compilar a instrumentação de controle. O copiador de testes omitia `C28Study.kt`, dependência de `C24SportTest.kt`. Nenhuma instalação foi validada nessa rodada. |
| [Nova matriz](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50887620763) | O [ajuste 5941791af](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/5941791afb32dc7407564cf517efc271b2f4b39a) alterou somente `scripts/c17/lab.sh`. Os seis cenários passaram nas 24 etapas com instalações FullDebug x86_64 em Android TV API 36. |
| [Assinatura protegida](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50891844573) e [anexo](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50892139528) | O fluxo protegido pela tag `tcl-signing-v3` assinou o artefato do build. No Cloud foram comparadas 1.100 entradas descompactadas, exceto metadados de assinatura. O APK baixado do link público é idêntico ao assinado. |

A migração cruzou os modos HTTP BLOCK, ASK e ALLOW com dois estados conjuntos de medição e DNS. Para cada combinação, a rotina criou dados na C27, instalou a C28 sem limpar dados, reabriu o aplicativo e reiniciou o emulador. Conferiu os hashes dos pacotes instalados, permissões, preferências, consumo e isolamento de três perfis sintéticos, incluindo favoritos, recentes, retomadas, atalhos e incidentes. Os APKs de instrumentação usam identidade de teste. A compatibilidade do FullRelease decorre da comparação de pacote, versão, certificado e ABI com o APK público da C27. Falta a instalação real na TCL.

O ensaio Android de um 404 transitório verificou a carga de 38.540 bytes, avanço dos contadores de áudio e vídeo e zero reaberturas. Outro ensaio mediu 426 ms de espera HLS. Esses ensaios não comprovam a exibição de cada quadro, o som audível nem a recuperação de um 404 permanente.

### Custo do histórico em JVM no Cloud

O [ensaio sintético](C28/validacao/LogBench.kt) executou a atualização e serialização reais do histórico em memória. Cada rodada percorreu uma hora simulada com 3.601 instantes e quatro registros anteriores. Houve dois aquecimentos e seis rodadas por modo em ordem alternada. [Resultados brutos](C28/validacao/cost.csv). Medianas da CPU e alocação da thread obtidas por ThreadMXBean.

| Carga por hora simulada | Atualizações em memória | JSON final | CPU da thread | Alocação cumulativa |
|---|---:|---:|---:|---:|
| Laço vazio | 0 | 0 | 0,041 ms | 0 B |
| Sessão normal | 121 | 3.998 B | 4,13 ms | 7.020.864 B |
| Quatro registros extensos e incidente a cada 15 s | 721 | 177.531 B | 645,30 ms | 1.435.657.100 B |

O caso extremo mostra o custo de reprocessar um histórico extenso. O volume alocado ao longo do ensaio pode superar muito o tamanho retido. A medição exclui DataStore, disco, decodificação e o restante do player. A contagem de atualizações não representa gravações físicas. O laço vazio mede só o custo de percorrer os instantes. Faltam comparações no aparelho com coleta ligada e desligada, incluindo inicialização, CPU, memória, pausas de coleta de lixo, quadros perdidos, HDR, sincronismo, retomada após interrupção e uso prolongado.

## Reprodução das verificações

Com Python 3.11 ou posterior, Android Build Tools 35.0.0, GitHub CLI e acesso aos artefatos durante a retenção, execute na raiz do projeto. O verificador aceita os dois APKs públicos mesmo após expirar o artefato sem assinatura. O recibo contém os hashes das bibliotecas para conferência futura.

```bash
v=docs/optimization/tcl-p755/C28/validacao
work=$(mktemp -d)
for n in 27 28; do
  curl -fLsS "https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-$n/NuvioTV-Plus-TCL-P755-Candidato-$n.apk" -o "$work/C$n.apk"
done
python3 "$v/conferir.py" "$ANDROID_HOME/build-tools/35.0.0" "$work/C27.apk" "$work/C28.apk" --receipt "$v/apk.json"
gh run download 50885395788 -n tcl-full-release-unsigned -D "$work/unsigned"
python3 "$v/conferir.py" "$ANDROID_HOME/build-tools/35.0.0" "$work/C27.apk" "$work/C28.apk" --receipt "$v/apk.json" --unsigned "$work/unsigned/tcl-full-release-unsigned.apk"
gh run download 50885395788 -n tcl-jvm-tests -D "$work/jvm"
gh run download 50887620763 -p 'tcl-upgrade-*' -D "$work/migrations"
python3 "$v/conferir-testes.py" "$work" > "$work/testes.json"
diff -u "$v/testes.json" "$work/testes.json"
```

Para o ensaio de serialização, em Linux com JDK 17+, Kotlin e dependências do projeto no cache do Gradle, gere o classpath de teste e rode o script no mesmo checkout. As medições variam com a máquina.

```bash
C25_WORK="$work" ./gradlew -I docs/optimization/tcl-p755/C25/lab/cp.gradle -PtclUnsignedRelease=true :app:testFullDebugUnitTest --tests '*C28LogTest' --rerun-tasks
bash "$v/bench.sh" "$work/testcp"
```
