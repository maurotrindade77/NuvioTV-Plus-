# FullBenchmark local

FullBenchmark é a variante minificada de ensaio para Android TV. A variante herda a configuração de release e usa a assinatura de debug existente. O build pode ser reproduzido com JDK 17, o SDK do projeto e as regras R8 versionadas.

## Entradas públicas

- Defina `NUVIO_SUPABASE_URL` e `NUVIO_SUPABASE_ANON_KEY` em `local.dev.properties` ou `local.properties`. FullBenchmark e FullDebug dão preferência ao primeiro arquivo. Use a URL aprovada e a chave pública anon do mesmo backend NuvioTV.
- O fluxo usado pelo workflow FullDebug extrai essas duas entradas públicas de um APK de referência conhecido. Execute `python3 scripts/full-debug-backend.py prepare /caminho/controle.apk /caminho/temporario.properties` e incorpore as entradas ao arquivo local escolhido, preservando as outras propriedades. A extração valida o hash da chave pública antes de escrever.
- Forneça a chave pública de cliente do TMDB em `TMDB_API_KEY` no `local.properties`. Preserve as configurações locais já existentes e mantenha os valores fora do histórico e dos logs.
- Use os mesmos valores, variante e configurações de execução para controle e candidato quando houver aparelho de ensaio.

## Build e inspeção

```sh
./gradlew :app:assembleFullBenchmark
apk=app/build/outputs/apk/full/benchmark/app-full-universal-benchmark.apk
python3 scripts/full-debug-backend.py verify /caminho/controle.apk "$apk"
python3 scripts/verify-tmdb-collections.py "$ANDROID_HOME/cmdline-tools/latest/bin/apkanalyzer" "$apk" \
  --approved-client-key-file /caminho/entrada-publica-tmdb.txt
```

Use o nome do APK universal indicado pelo Gradle caso o ambiente tenha uma convenção de saída diferente. O primeiro script valida a URL, o cliente público e as ABIs no próprio DEX. O segundo confere no DEX o valor autorizado vindo do arquivo que contém apenas a chave pública e consulta endpoints de catálogo e IDs externos. A comparação funciona quando a minificação incorpora a constante BuildConfig nos consumidores. Uma sessão autenticada e uma execução Macrobenchmark exigem um runtime Android de ensaio.

O R8 usa `app/proguard-rules.pro`. As duas supressões específicas cobrem a anotação `lombok.Generated` de retenção em classe e `sun.net.spi.nameservice.NameServiceDescriptor`, a SPI antiga do DNS do JVM desktop anunciada pelo JAR dnsjava. Os caminhos Android da Cloudflare constroem mensagens e endereços por meio das APIs dnsjava e não instanciam o provedor desktop. As regras existentes do Media3 continuam a proteger os nomes usados na reflexão. Use `app/build/outputs/mapping/fullBenchmark/mapping.txt` e a inspeção do DEX para conferir membros e assinaturas.
