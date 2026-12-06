# Custódia e distribuição da TCL P755

Para o C10 e versões posteriores, use a [receita de assinatura atual](ASSINATURA-TCL.md#a-partir-do-c10). Este documento registra a custódia do C09 e o fluxo protegido da revisão que usava o certificado do C09.

O C09 publicado usa o pacote `com.nuvioplus.tv.tclp755`, `versionCode 1093` e o certificado SHA-256 `0300b3a5a59c75a1facaffffc7cbc1a1ebbaeb6d322eecf33b87df7996c7d209`.

## Colocar uma cópia sob controle do proprietário

1. Guarde o arquivo cifrado `NuvioTV-Plus-TCL-P755-Recuperacao-C09.tar.gpg` fora do Codex. O SHA-256 do arquivo cifrado é `0b449156a3a337ff1015ce13ad14adbb9627db7c285a16f43f9ca03c39856b56`.
2. Em uma sessão privada do Desktop do Cloud, abra o arquivo de frase indicado na entrega e guarde a frase diretamente no seu gerenciador de senhas, separado do arquivo cifrado. Mantenha a frase e os arquivos decifrados fora da conversa e do GitHub.
3. No seu computador ou num ambiente privado autorizado, restaure a cópia com GnuPG. Digite a frase no prompt do GnuPG. Os comandos abaixo funcionam em Bash no Linux ou no WSL.

```bash
set -o pipefail
umask 077
mkdir -m 700 recuperacao-tcl
gpg --decrypt NuvioTV-Plus-TCL-P755-Recuperacao-C09.tar.gpg | tar -xf - -C recuperacao-tcl
(cd recuperacao-tcl && sha256sum -c SHA256SUMS --status)
```

O backup contém o PKCS#12 original, a credencial de assinatura, o alias, a impressão digital, as entradas públicas de login e TMDB, a receita de build fixada no C09 e o recibo daquele APK. Para build local com a chave restaurada, use `local-publico.properties` como `local.properties` ignorado e as variáveis do [roteiro de assinatura local](ASSINATURA-TCL.md). O original também permanece no cofre local da máquina Cloud.

## Ativação pelo proprietário no GitHub

A revisão revisada para o assinador é `744923ce81c79a0ea82caf7388f037b79dc84c7c`. O job protegido lê o script dessa tag. A compilação trabalha na branch `nuviotv-tv-p755` e entrega um APK sem assinatura. O job protegido só consome os dados do artefato aprovado e nunca faz checkout do código a ser compilado.

1. Em **Settings → Rules → Rulesets** crie um ruleset **ativo para tags**, restrito à tag exata `tcl-signing-v1`. Marque **Restrict updates** e **Restrict deletions**, com a lista de bypass vazia. Depois de conferir a revisão do assinador, crie a tag uma única vez.

   ```bash
   git fetch origin nuviotv-tv-p755
   git tag tcl-signing-v1 744923ce81c79a0ea82caf7388f037b79dc84c7c
   git push origin refs/tags/tcl-signing-v1
   ```

2. Em **Settings → Environments** crie `tcl-p755-signing`. Em **Deployment branches and tags**, escolha **Selected branches and tags** e adicione uma única regra do tipo **Tag**, com o nome `tcl-signing-v1`. Selecione `maurotrindade77` como único **Required reviewer**, marque **Prevent self-review** e desative o bypass administrativo. Use outra identidade autorizada para iniciar a execução, de modo que a conta proprietária possa revisá-la.
3. Só depois de conferir a tag protegida e as regras do ambiente, cadastre os dois Secrets de **ambiente**, usando a cópia restaurada na sua máquina privada. Os valores seguem pela entrada padrão, sem serem exibidos. Faça o login no `gh` com sua conta proprietária.

   ```bash
   gh auth login --hostname github.com --web
   repo=maurotrindade77/NuvioTV-Plus-
   base64 < recuperacao-tcl/distribuicao.p12 | tr -d '\r\n' |
     gh secret set TCL_SIGNING_P12_BASE64 --repo "$repo" --env tcl-p755-signing
   tr -d '\r\n' < recuperacao-tcl/store-pass |
     gh secret set TCL_SIGNING_PASSWORD --repo "$repo" --env tcl-p755-signing
   ```

   O build sem assinatura usa o Secret de **repositório** `TMDB_PUBLIC_CLIENT_KEY`, que funcionou no C09. Se precisar recuperá-lo, use a entrada pública do backup.

   ```bash
   sed -n 's/^TMDB_API_KEY=//p' recuperacao-tcl/local-publico.properties | tr -d '\r\n' |
     gh secret set TMDB_PUBLIC_CLIENT_KEY --repo "$repo"
   ```

4. Peça a uma identidade autorizada diferente do revisor para disparar a prova na tag. Revise o resumo do job **Record TCL signing request for the reviewer** e aprove o ambiente. Confira no passo de assinatura a impressão digital do certificado da revisão protegida. Esse modo assina apenas uma fixture e não publica nem reempacota o C09.

   ```bash
   gh workflow run pr-full-debug-build.yml --repo maurotrindade77/NuvioTV-Plus- \
     --ref tcl-signing-v1 -f tcl_signing_mode=probe
   ```

   A prova bem-sucedida no runner do GitHub é o critério para considerar a independência validada. Para trocar de conta ou ambiente Codex, o proprietário concede ao novo ambiente acesso ao fork, ao push da branch e ao disparo do Actions. A chave continua no ambiente protegido e o proprietário continua aprovando cada assinatura.

## Publicar uma próxima versão

1. Atualize o código e a versão na branch `nuviotv-tv-p755`. No Actions, execute **PR Full Debug Build** nessa branch com `tcl_unsigned_release=true`. O job roda os testes JVM, compila FullRelease, valida login/TMDB públicos e disponibiliza o APK sem assinatura com a revisão de origem e o SHA-256. Confira o resumo do job antes de solicitar a assinatura.
2. Após sucesso no build, a identidade autorizada despacha o mesmo workflow na tag protegida com `tcl_signing_mode=publish`. Informe `tcl_build_run`, `tcl_source_sha`, `tcl_unsigned_sha256`, `tcl_candidate_tag` e `tcl_version_code`. O proprietário confere no resumo de revisão que os cinco valores correspondem à entrega aprovada e libera o ambiente.
3. O assinador confirma o job de origem, confere o pacote, versão, hash e quatro ABIs, assina com o certificado original, valida o APK e só publica depois de comparar o único asset da pré-release com o digest local. O resumo do job informa o link direto. Um draft existente exige inspeção pelo proprietário antes de tentar nova publicação.

## Estado registrado

| Etapa | Situação |
| --- | --- |
| Chave original e configuração do C09 | Preservadas na cópia cifrada e na custódia local. O C09 [continua publicado](https://github.com/maurotrindade77/NuvioTV-Plus-/releases/tag/tcl-p755-candidato-09). |
| Restauração | Validei os checksums internos e a igualdade do PKCS#12 restaurado com o original. Um APK mínimo foi assinado com o material restaurado. |
| Infraestrutura | Workflow e script publicados. YAML e blocos Bash validados. A prova local do script usou a chave restaurada e regras do GitHub simuladas. Também foram executadas as rejeições para a branch, uma tag sem proteção e a tentativa de publicar no modo de prova. |
| Ambiente GitHub e Secrets protegidos | Pendentes de configuração pelo proprietário. O GitHub devolveu HTTP 403 ao tentar cadastrar o ambiente e ao consultar a chave pública de Secrets com a integração atual. Nenhum dado de assinatura foi enviado nessas operações. |
| Independência real | Pendente de uma execução `probe` aprovada e bem-sucedida em `tcl-p755-signing`. A restauração local e a compilação do C09 comprovam etapas diferentes. |

[GitHub Environments](https://docs.github.com/actions/deployment/targeting-different-environments/using-environments-for-deployment) · [Rulesets](https://docs.github.com/repositories/configuring-branches-and-merges-in-your-repository/managing-rulesets/creating-rulesets-for-a-repository) · [Configurações do repositório](https://github.com/maurotrindade77/NuvioTV-Plus-/settings)
