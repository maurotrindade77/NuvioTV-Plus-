# Evidências da C45

[Relatório de publicação](../../RELATORIO-TCL-P755-C45.md) · [Dados locais](local/)

O código publicado tem o SHA `5e500b72d2dc09b9135b8705de99d70b6ba0fff7`. Os resultados registrados aqui referem-se a essa árvore e ao controle publicado da C44. Os diretórios de trabalho abaixo são externos ao repositório. Os arquivos grandes de testes ficam nos artefatos temporários do GitHub Actions, sujeitos ao prazo de retenção. Os CSV, recibos e resumos permanecem nesta pasta.

## Conferir os APKs

Com Python 3.11 ou mais recente, JDK 17 e Android Build Tools 35.0.0, execute o bloco a partir da raiz do repositório. A opção de comparar a entrada sem assinatura exige acesso ao artefato do build. A comparação das versões públicas usa o recibo gravado.

```bash
set -euo pipefail
repo=maurotrindade77/NuvioTV-Plus-
v="$PWD/docs/optimization/tcl-p755/C45/validacao"
tmp=$(mktemp -d)
bt="$ANDROID_HOME/build-tools/35.0.0"
for i in 44 45; do
    curl --fail --location --silent --show-error --retry 3 "https://github.com/$repo/releases/download/tcl-p755-candidato-$i/NuvioTV-Plus-TCL-P755-Candidato-$i.apk" -o "$tmp/c$i.apk"
done
python3 "$v/conferir.py" "$bt" "$tmp/c44.apk" "$tmp/c45.apk" --receipt "$v/recibo.json"
```

O verificador compara as assinaturas v2 e v3, o certificado, o pacote, a versão, a revisão, o alinhamento, a ABI e os hashes das bibliotecas. O SHA-256 do arquivo inteiro identifica o APK público. Em `artefatos.tsv`, os hashes são dos respectivos **ZIP** fornecidos pelo Actions.

## Recalcular a partir dos artefatos

As instruções continuam na mesma sessão, com o GitHub CLI autenticado para ler artefatos. Os arquivos de trabalho são criados em uma pasta temporária. Não use Python com a opção de otimização que desativa as asserções.

```bash
gh run download 52315739298 -R "$repo" -n tcl-jvm-tests -D "$tmp/jvm44"
gh run download 52359584730 -R "$repo" -n tcl-jvm-tests -D "$tmp/jvm"
gh run download 52359584730 -R "$repo" -n tcl-full-release-unsigned -D "$tmp/unsigned"
gh run download 52361695814 -R "$repo" -p 'tcl-*' -D "$tmp/primeira"
python3 "$v/conferir.py" "$bt" "$tmp/c44.apk" "$tmp/c45.apk" --unsigned "$tmp/unsigned/tcl-full-release-unsigned.apk" --receipt "$v/recibo.json"
python3 "$v/cobertura.py" "$tmp/jvm44" "$tmp/jvm" > "$tmp/cobertura.json"
python3 "$v/conferir-testes.py" "$tmp" > "$tmp/testes.json"
python3 "$v/intervalos.py" "$tmp/primeira" > "$tmp/intervalos.json"
python3 "$v/temporizador.py" "$tmp/primeira" > "$tmp/temporizador.json"
python3 "$v/vod.py" "$tmp/primeira" > "$tmp/vod.csv"
python3 "$v/cenas.py" "$tmp/primeira" "$tmp"
cp "$v/tempos.py" "$tmp/"
python3 "$tmp/tempos.py" "$v/../../C44/validacao/cenas.csv" > "$tmp/tempos.json"
for file in cenas.csv retorno1.csv vod.csv cobertura.json intervalos.json temporizador.json tempos.json; do
    cmp "$tmp/$file" "$v/$file"
done
```

A ordem de alguns campos JSON pode variar. `testes.json` contém a auditoria dos casos da C45, as medições de migração e os resultados da suíte Android. `intervalos.json` cobre oito execuções de dois casos cada. A e C nos nomes do laboratório identificam, respectivamente, o controle C44 e a candidata C45.

Os tempos e as posições nos CSV estão em milissegundos, salvo `firstScheduledVideoUs` em microssegundos. Em `cenas.csv`, `first_surface_jump` corresponde à primeira imagem observada, `visual_jump` ao deslocamento na retomada conjunta e `joint` à espera até essa retomada. O valor em `toB` identifica o sentido da troca. `none_recorded` indica que não há evento daquele tipo na amostra. O registro não prova, por si só, que a troca falhou. Em `vod.csv`, um campo vazio indica uma medida ausente. A coluna `errors` conta notificações de erro do player e `http502` conta respostas do servidor.


## Verificação local das cenas

O controle local contém 120 segmentos de vídeo sintético de 3,003 segundos. O arquivo `local/timeline.sha256` identifica a mídia usada. O artefato histórico `timeline` da execução 52195555949 pode ser usado enquanto estiver disponível e os arquivos coincidirem com essa lista. A geração de uma nova mídia pode mudar os hashes. As entradas de `local/entradas.csv` são 24 capturas dos ensaios pareados da C43 e C44, incluindo a ocorrência sem confirmação da C44. Não há requisições a canais reais.

Com o código compilado da C45, JDK 17 e o kit extraído em `$tmp/kit/Midia`, use os comandos abaixo. O script reaproveita o compilador e as dependências da bancada C43. Opcionalmente, defina JARS e MEDIA3_DECODER_AAR para usar o cache local.

```bash
(cd "$tmp/kit/Midia" && sha256sum -c "$v/local/timeline.sha256")
python3 "$v/../../C44/validacao/preparar-controle.py" "$tmp/kit"
bash "$v/../../C44/validacao/local/comparar.sh" "$PWD" "$tmp/kit" "$tmp/historico" 44
cmp "$tmp/historico/direita44.csv" "$v/../../C44/validacao/local/direita44.csv"
bash "$v/local/executar.sh" "$PWD" "$tmp/kit" "$tmp/resultados"
for f in ancoras bancada janelas reexecucao repeticao transporte; do
    cmp "$tmp/resultados/$f.csv" "$v/local/$f.csv"
done
```

O número 44 no primeiro comando de comparação seleciona as expectativas históricas da C44, sem mudar o código sob teste. A comparação cobre 140 capturas, 110 retornos, 512 casos de cadência e 216 casos de fronteira. A bancada nova exercita o código de decisão e os leitores TS com relógio controlado. As verificações de unicidade em memória excluem o custo de rede. A latência real, o instante de apresentação no painel e a disponibilidade dos servidores dependem de observação em dispositivo físico.
