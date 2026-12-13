# C18 · Distribuição TCL P755

A distribuição mantém o APK padrão `NuvioTV-Plus-TCL-P755-Candidato-18.apk` em `armeabi-v7a`. Ao habilitar `tcl_include_arm64`, o mesmo commit e a mesma FullRelease produzem também `NuvioTV-Plus-TCL-P755-Candidato-18-ARM64.apk`, em `arm64-v8a`. Ambos usam o pacote `com.nuvioplus.tv.tclp755`, a versão `1.2.0-beta.4-tcl-c18`, o código 1103 e o certificado da C17. A TCL P755 já confirmada como ARM32 continua com o primeiro arquivo. Use o segundo em aparelhos cujo Android declare suporte a `arm64-v8a`.

## Ativação do assinador pelo proprietário

1. Revise e integre o código da C18 à branch `nuviotv-tv-p755`. Confira a definição do workflow, `scripts/tcl-protected-release.sh` e `scripts/verify_tcl_abi.py` no SHA que vai receber a tag do assinador.
2. Inclua `refs/tags/tcl-signing-v4` no [ruleset de assinatura TCL](https://github.com/maurotrindade77/NuvioTV-Plus-/rules/29056911). Mantenha as restrições de atualização e exclusão, as tags antigas e a lista de bypass vazia. Crie a tag leve `tcl-signing-v4` no commit revisado e confirme o SHA e a proteção. A tag `tcl-p755-candidato-18` é uma referência separada para o commit da aplicação.
3. No [ambiente de assinatura TCL](https://github.com/maurotrindade77/NuvioTV-Plus-/settings/environments), substitua a seleção exclusiva da tag `tcl-signing-v3` por `tcl-signing-v4` em `tcl-p755-signing`. Mantenha os secrets existentes e o bypass administrativo desabilitado. A v4 exige uma política de deployment exclusiva para a sua tag e valida o certificado original. As releases já publicadas continuam disponíveis.
4. Com a sessão GitHub do proprietário, dispare `PR Full Debug Build` na tag `tcl-signing-v4` com `tcl_signing_mode=probe`. Confira o job protegido e o certificado esperado. O probe assina um fixture efêmero, sem exportar APK.

## Build, assinatura e publicação

1. Dispare `PR Full Debug Build` na branch `nuviotv-tv-p755` com `tcl_unsigned_release=true` e `tcl_include_arm64=true`. Para uma entrega só ARM32, deixe a segunda opção desabilitada. Confira o sucesso do build, o SHA do commit, os testes e os hashes individuais de `tcl-full-release-unsigned`. A CI verifica ELF, configuração pública de login, TMDB e ausência da permissão do atualizador em cada APK.
2. Para o build aprovado, crie a tag leve `tcl-p755-candidato-18` no SHA exato. Confira que o código 1103 continua livre e superior aos publicados antes de iniciar esta entrega. Reserve o rascunho da pré-release na mesma tag com `target_commitish` igual ao SHA de build e uma linha própria `TCL_VERSION_CODE=1103`.
3. Na tag `tcl-signing-v4`, dispare o workflow como proprietário com `tcl_signing_mode=publish`, `tcl_build_run`, `tcl_source_sha`, `tcl_unsigned_sha256` (ARM32), `tcl_unsigned_arm64_sha256` (ARM64 quando pedida), `tcl_candidate_tag=tcl-p755-candidato-18` e `tcl_version_code=1103`. Use o mesmo run de build para os dois hashes. A assinatura valida o conjunto completo e produz `tcl-full-release-signed` com os dois APKs, revisão e recibo.
4. Crie o manifesto no GitHub como blob. Use os hashes dos APKs **assinados** e os tamanhos internos em bytes. O exemplo usa valores de preenchimento. Omita `arm64` no caso ARM32 isolado. Com `publish: true`, o workflow publica a pré-release depois de verificar todos os arquivos. Omitir `publish` deixa os arquivos verificados no rascunho.

```json
{
  "tag": "tcl-p755-candidato-18",
  "build_sha": "<SHA da aplicação>",
  "release_id": 0,
  "signing_run": 0,
  "asset": "NuvioTV-Plus-TCL-P755-Candidato-18.apk",
  "sha256": "<SHA-256 ARM32 assinado>",
  "size": 0,
  "arm64": {
    "asset": "NuvioTV-Plus-TCL-P755-Candidato-18-ARM64.apk",
    "sha256": "<SHA-256 ARM64 assinado>",
    "size": 0
  },
  "publish": true
}
```

5. Dispare a branch `nuviotv-tv-p755` com `tcl_candidate_manifest` igual ao SHA do blob. Confira a conclusão do job **Verify and upload the signed TCL candidate**. Antes da publicação, o job valida a origem protegida, a revisão, o certificado, alinhamento, ABIs, pacote, versão e hashes. Uma retomada reaproveita apenas o anexo idêntico. Ao final, baixe os APKs pelo link público, recalcule os dois hashes e confira a instalação e a reprodução em um aparelho de cada ABI. O ensaio de CPU da C17 permanece uma questão separada da distribuição.

`python3 scripts/test_tcl_release.py` verifica localmente as regras de ABI, a ordem das etapas e casos de erro do upload. O teste usa fixtures e não produz APK instalável.
