# Assinatura e continuidade da Multilaser TL042

O pacote de distribuição é `com.nuvioplus.tv.multilasertl042`. O Candidato 01 usa `versionCode` 1091. A impressão digital SHA-256 do certificado permanente está em [multilaser-signing.sha256](../../../gradle/multilaser-signing.sha256).

1. Guarde o backup GnuPG e a frase de recuperação separadamente, sob controle do proprietário. Restaure o backup em um diretório privado com permissões restritas. Abra o PKCS#12 com a senha interna do backup, confirme a impressão digital do certificado e valide a posse da chave com uma assinatura de prova. Exclua a cópia de trabalho da área de assinatura ao terminar.
2. Compile o APK universal `FullRelease` minificado para as quatro ABIs. O APK pode ser compilado sem assinatura no workflow **PR Full Debug Build**, com a opção `multilaser_unsigned_release` e a branch Multilaser. Preserve a revisão, o mapeamento R8 e os hashes produzidos nesse build.
3. Confira os hashes e a revisão antes de assinar. Alinhe o APK antes da assinatura e use `apksigner` em um ambiente autorizado com o PKCS#12 restaurado. Forneça a senha via arquivo privado, sem colocá-la em argumentos de texto, logs, GitHub ou metadados. Verifique a assinatura, a impressão digital aprovada, o pacote, a versão, as ABIs e o APK publicado.
4. Em cada versão posterior, mantenha o mesmo pacote e certificado, aumente o `versionCode` e preserve a compatibilidade dos dados. Distribua o APK avulso e instrua os usuários a instalá-lo por cima do anterior, sem desinstalar ou limpar os dados. Registre a revisão compilada, o SHA-256 do APK, o certificado e o link direto de cada entrega.

## Prova de assinatura protegida no GitHub Actions

A prova usa um APK mínimo de outro pacote, criado no runner. O job verifica o certificado do C01 e descarta o APK de teste no fim. Não requer mudanças na versão do app nem cria uma release.

1. Em **Settings → Rules → Rulesets**, proteja a tag exata `multilaser-signing-v1` com restrições a atualizações e exclusões e sem bypass. Aponte a tag para a revisão que contém o workflow de assinatura já revisado.
2. Em **Settings → Environments**, configure `multilaser-tl042-signing`. Desative o bypass administrativo e use **Selected branches and tags** com uma única regra, do tipo **Tag**, para `multilaser-signing-v1`. Mantenha a chave da TCL em seu ambiente próprio.
3. Depois de confirmar a proteção, cadastre os dois segredos nesse ambiente: `MULTILASER_SIGNING_P12_BASE64` com o PKCS#12 da Multilaser C01 codificado em base64, e `MULTILASER_SIGNING_PASSWORD` com a senha interna do PKCS#12. Use a cópia sob custódia do proprietário, que deve conter uma única chave privada. Cadastre os valores diretamente nos Secrets de ambiente do GitHub.
4. Na conta proprietária, execute **PR Full Debug Build** na tag protegida com `multilaser_signing_probe=true`. Em um terminal autenticado no GitHub, o comando equivalente é:

```sh
gh workflow run pr-full-debug-build.yml --repo maurotrindade77/NuvioTV-Plus- \
  --ref multilaser-signing-v1 -f multilaser_signing_probe=true
```

Confirme que **Check Multilaser signing protection** e **Verify the permanent Multilaser C01 certificate** passaram. O resumo do segundo job registra a impressão digital pública do certificado. Essa prova valida a chave e o ambiente para preparar uma futura entrega protegida.
