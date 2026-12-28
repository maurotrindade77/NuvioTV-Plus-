# Evidências da C44

[Relatório de publicação](../../RELATORIO-TCL-P755-C44.md) · [Dados locais anteriores](local/)

O código publicado tem o SHA `02906b16c0dd2b481f222332d517cbc1ab51c4f9`. Os resultados registrados aqui referem-se a essa árvore e ao controle publicado da C43. Os diretórios de trabalho abaixo são externos ao repositório. Os arquivos grandes de testes ficam nos artefatos temporários do GitHub Actions, sujeitos ao prazo de retenção. Os CSV, recibos e resumos permanecem nesta pasta.

## Conferir os APKs

Com Python 3.11 ou mais recente, JDK 17 e Android Build Tools 35.0.0, execute o bloco a partir da raiz do repositório. A opção de comparar a entrada sem assinatura exige acesso ao artefato do build. A comparação das versões públicas usa o recibo gravado.

```bash
set -euo pipefail
repo=maurotrindade77/NuvioTV-Plus-
v="$PWD/docs/optimization/tcl-p755/C44/validacao"
tmp=$(mktemp -d)
bt="$ANDROID_HOME/build-tools/35.0.0"
for i in 43 44; do
    curl --fail --location --silent --show-error --retry 3 "https://github.com/$repo/releases/download/tcl-p755-candidato-$i/NuvioTV-Plus-TCL-P755-Candidato-$i.apk" -o "$tmp/c$i.apk"
done
python3 "$v/conferir.py" "$bt" "$tmp/c43.apk" "$tmp/c44.apk" --receipt "$v/recibo.json"
```

O verificador compara as assinaturas v2 e v3, o certificado, o pacote, a versão, a revisão, o alinhamento, a ABI e os hashes das bibliotecas. O SHA-256 do arquivo inteiro identifica o APK público. Em `artefatos.tsv`, os hashes são dos respectivos **ZIP** fornecidos pelo Actions.

## Recalcular a partir dos artefatos

As instruções continuam na mesma sessão, com o GitHub CLI autenticado para ler artefatos. Os arquivos de trabalho são criados em uma pasta temporária. Não use Python com a opção de otimização que desativa as asserções.

```bash
gh run download 52195538676 -R "$repo" -n tcl-jvm-tests -D "$tmp/jvm43"
gh run download 52315739298 -R "$repo" -n tcl-jvm-tests -D "$tmp/jvm"
gh run download 52315739298 -R "$repo" -n tcl-full-release-unsigned -D "$tmp/unsigned"
gh run download 52315745007 -R "$repo" -p 'tcl-*' -D "$tmp/primeira"
python3 "$v/conferir.py" "$bt" "$tmp/c43.apk" "$tmp/c44.apk" --unsigned "$tmp/unsigned/tcl-full-release-unsigned.apk" --receipt "$v/recibo.json"
python3 "$v/cobertura.py" "$tmp/jvm43" "$tmp/jvm" > "$tmp/cobertura.json"
python3 "$v/conferir-testes.py" "$tmp" > "$tmp/testes.json"
python3 "$v/intervalos.py" "$tmp/primeira" > "$tmp/intervalos.json"
python3 "$v/temporizador.py" "$tmp/primeira" > "$tmp/temporizador.json"
python3 "$v/vod.py" "$tmp/primeira" > "$tmp/vod.csv"
python3 "$v/cenas.py" "$tmp/primeira" "$tmp"
cp "$v/tempos.py" "$tmp/"
python3 "$tmp/tempos.py" "$v/../../C43/validacao/cenas.csv" > "$tmp/tempos.json"
for file in cenas.csv retorno1.csv vod.csv cobertura.json intervalos.json temporizador.json tempos.json; do
    cmp "$tmp/$file" "$v/$file"
done
```

A ordem de alguns campos JSON pode variar. `testes.json` contém a auditoria dos casos da C44, as medições de migração e os resultados da suíte Android. `intervalos.json` cobre oito execuções de dois casos cada. A e C nos nomes do laboratório identificam, respectivamente, o controle C43 e a candidata C44.

Os tempos e as posições nos CSV estão em milissegundos, salvo `firstScheduledVideoUs` em microssegundos. Em `cenas.csv`, `first_surface_jump` corresponde à primeira imagem observada, `visual_jump` ao deslocamento na retomada conjunta e `joint` à espera até essa retomada. O valor em `toB` identifica o sentido da troca. `none_recorded` indica que não há evento daquele tipo na amostra. O registro não prova, por si só, que a troca falhou. Em `vod.csv`, um campo vazio indica uma medida ausente. A coluna `errors` conta notificações de erro do player e `http502` conta respostas do servidor.

## Controle local

O controle de mídia é o artefato `timeline` da execução 52195555949, ID 18009693010, com SHA-256 do ZIP `419bb73a56d352c8cf9279ab8d0c21085c6bf476b912e9164dfdaf25121ca425`. Extraia-o em `$tmp/kit/Midia`. Valide o arquivo `timeline.sha256` dentro dessa pasta. A partir da raiz do repositório, `python3 "$v/preparar-controle.py" "$tmp/kit"` recria os dois CSV auxiliares em uma cópia descartável usando ffprobe e a matriz histórica da C41.

Os scripts `local/comparar.sh`, `../../C43/validacao/local/comparar.sh` e `../../C42/validacao/local/executar.sh` usam esse conjunto. Para o último, os argumentos são a raiz da árvore C44, o diretório do kit e `--tls`. O resultado em `https-final.csv` exclui a linha inicial de contagem dos casos históricos. Compare as decisões e os destinos. A duração depende do processador, da rede local simulada e do escalonamento.
