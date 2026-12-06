# TCL P755 · identidade e receita de assinatura

## A partir do C10

O C10 usa o pacote `com.nuvioplus.tv.tclp755`, o `versionCode` 1094 e o novo certificado TCL P755 com SHA-256 `d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d`. Desinstale o C09 antes de instalar o C10. Reutilize a chave do C10 e aumente o `versionCode` para que as próximas versões instalem por cima.

O procedimento para uso pessoal compila `FullRelease` sem assinatura em **PR Full Debug Build**, com `tcl_unsigned_release=true` na branch `nuviotv-tv-p755`. Confira a revisão e o SHA-256 do artefato, alinhe com `zipalign -P 16` e assine com `apksigner`, usando o PKCS#12 privado e o alias `nuvioplus-tcl-p755`. Passe a senha por arquivo privado com `--ks-pass file:CAMINHO`. Use `apksigner verify --verbose --print-certs` para conferir o certificado acima e publique o APK assinado em uma pré-release que aponte para a revisão compilada.

As informações sobre custódia do C09 e o workflow protegido estão no [roteiro de recuperação e distribuição](CUSTODIA-E-DISTRIBUICAO.md).

## Decisão dependente da instalação

- Se a cópia instalada tiver um pacote que podemos preservar e houver acesso autorizado ao assinante correspondente, configure FullRelease com esse pacote, confirme certificado ou lineage na API da TV, e escolha versionCode superior ao instalado e coerente com o histórico daquele pacote. FullRelease pode preservar `com.nuviodebug.com` se essa for a instalação identificada. A escolha do tipo de build e a escolha de applicationId são independentes.
- Se o pacote e o certificado forem incompatíveis, atualizar por cima exige recuperar o material de assinatura compatível, ou uma rotação válida para a API de destino. O certificado público identifica a chave e serve para a conferência. Para instalar com outro pacote, uma versão pode coexistir, mas usa outro armazenamento. Verifique o que a sincronização recupera e quais ajustes locais exigem migração autorizada.
- A versão técnica conserva `com.nuvio.tv`, `versionCode 1083` e `versionName 1.2.0-beta.4` para inspecionar a configuração. Estes valores não definem a progressão de entrega. A recuperação deve ter caminho aprovado para a assinatura e os dados atuais. Um APK antigo pode ser bloqueado por downgrade; quando necessário, preparar código compatível com o estado dos dados e versionCode superior.

## Build local e guarda segura

1. Resolva e registre pacote, API, código instalado e certificado com o coletor. Compare contra o certificado público esperado e mantenha uma cópia controlada dessa identificação.
2. Use um keystore já aprovado sob custódia do proprietário. Guarde material privado e cópia de recuperação cifrada fora do repositório. Disponibilize a chave apenas ao ambiente de assinatura, por referências `NUVIO_RELEASE_STORE_FILE`, `NUVIO_RELEASE_KEY_ALIAS`, `NUVIO_RELEASE_STORE_PASSWORD` e `NUVIO_RELEASE_KEY_PASSWORD` de um provedor de segredos. Esse mecanismo tem precedência sobre `local.properties` para assinatura. Configure `CI_USE_DEBUG_SIGNING=false` e cheque o certificado resultante. A chave técnica existente e a chave efêmera de PR servem ao ensaio.
3. Prepare `local.properties` ignorado com `NUVIO_SUPABASE_URL`, `NUVIO_SUPABASE_ANON_KEY`, o `NUVIO_SUPABASE_FALLBACK_URL` aprovado se houver, `TMDB_API_KEY` público e configurações opcionais somente quando aprovadas. A receita Release lê produção desse arquivo. Debug e Benchmark consultam antes `local.dev.properties` para as três entradas Supabase. O domínio padrão dos links de login por TV e pareamento é o mesmo nos caminhos revisados. A compilação técnica usou os valores públicos conferidos com o FullDebug aprovado. Nenhuma configuração de fallback externo foi acrescentada.
4. Com as decisões e entradas já resolvidas, execute `./gradlew :app:assembleFullRelease` na revisão de entrega. Verifique o resultado com `apksigner verify --verbose --print-certs`, `aapt dump badging` e SHA‑256. Contabilize assinantes ativos para a API da TV e lineage se existir. O recibo registra também o certificado esperado e a comparação. Promova o mesmo hash que foi testado.
5. O workflow `android-release.yml` só gera metadados e notas em `dry-run`. `draft` e `publish` produzem APK e escrevem uma release no GitHub. Quando houver intenção de publicar, revise a regra de bump e a referência e trate commits documentais posteriores como documentação, não como a revisão compilada.

Leituras de referência [Atualização de apps](https://developer.android.com/google/play/app-updates) · [Assinatura de apps Android](https://developer.android.com/studio/publish/app-signing) · [apksigner](https://developer.android.com/tools/apksigner)
