# Validação reproduzível da C40

O controle é a C39 publicada, revisão `bd609d8cc970304ce75b6251cec6d2c83e49e3d4`, código 1124. A candidata é `c5101ec5405fea6d6cb7f1e4f5c04f574ca1e66f`, código 1125. Os dois lotes de Android usam a mesma árvore. Os controles executam o código do aplicativo da C39 e recebem a instrumentação comum. Nenhum destes testes usa os canais pessoais do usuário.

## Conferências sem acessar o GitHub

Na pasta deste arquivo com Python 3.11 ou superior, use os CSVs e JSONs reduzidos para recalcular os totais.

```bash
set -euo pipefail
python3 -B resumo.py | cmp - resumo.json
python3 -B amostras.py | cmp - amostras.json
```

Em `cenas.csv`, cada linha representa uma troca. As 36 trocas de cada versão em cada rodada de pares também aparecem em `trocas.csv`. Não some essas duas fontes. As demais 13 linhas por versão vêm dos ensaios simples, longos e de controle. `diferencas.csv` compara C40 menos C39 na mesma ordem, par, repetição e cenário. `resumo-pares.py` separa as ordens ACCA e CAAC. Uma diferença positiva indica mais tempo até o avanço conjunto detectado. Atrasos de amostragem e de emulação afetam a medição. Não é uma estimativa independente por aparelho.

Em `tela.csv`, os tempos são em milissegundos desde o comando. `frame`, `audio`, `play` e `joint` representam o callback de vídeo, o relógio do áudio, a reprodução e a primeira observação de avanço conjunto. Campos vazios preservam amostras ausentes. `loading_off` é a primeira sondagem em que o estado da cobertura está desligado. `readings` guarda apenas trios numéricos de início, fim e marcador da captura sintética. Valores −1 e −2 significam marcador ilegível e captura indisponível. A primeira leitura é um limite de observação. O teste não detecta tudo o que se exibe entre capturas. Cada unidade do marcador equivale a 1001/24 ms. `first_delta` mede a distância até a posição absoluta no comando. O p95 usa o posto superior.

## Kit técnico enviado para a C40

A partir da raiz do projeto, com o ZIP do usuário extraído em `KIT`, JDK 17 ou superior, curl, unzip e acesso ao Maven Central, execute o comando abaixo. Ele compila o leitor e os verificadores da aplicação sobre a mídia sintética. O servidor HTTPS opcional aceita apenas conexões locais e usa um certificado temporário próprio. O diretório temporário é descartado no fim.

```bash
bash docs/optimization/tcl-p755/C40/validacao/reproduzir.sh "$KIT" --tls
```

`C40.kt` compara 120 PTS e as 260 decisões com os dados do kit. Os horários de referência e os números dos clipes pertencem ao gerador. O aplicativo recebe os bytes, a posição e as playlists. A coluna `bytes` de `ensaio.csv` exclui a playlist. O teste TLS inclui os 494 bytes da playlist, mede os bytes de corpo entregues ao leitor e permite expiração por orçamento. A tabela `https.csv` registra uma execução completa. Os tempos variam a cada execução. O ensaio exercita o cliente JVM e os filtros de origem, sem instanciar um player Android ou simular o DNS da TV. Uma evidência elegível no servidor local ainda precisa passar pelo carregador normal. O ensaio não prova a aplicação de um seek na TV.

## Relatórios brutos das execuções

Os identificadores, tamanhos e hashes dos arquivos compactados constam de `artefatos.json`. O GitHub limita a retenção dos artefatos. Para cada rodada, extraia em `$LAB/primeira` e `$LAB/segunda` as pastas `tcl-repair-*`, `tcl-upgrade-*` e `tcl-android-fixtures`, mantendo os nomes. Use o resultado final do trabalho repetido para a verificação de aprovação e mantenha a primeira falha separada. Extraia os arquivos XML de `tcl-jvm-tests` das execuções 52027021967 e 52048737167 em `$LAB/jvm39` e `$LAB/jvm` respectivamente. Use um caminho absoluto para `LAB`.

```bash
set -euo pipefail
out=$(mktemp -d)
python3 -B conferir-testes.py "$LAB" > "$out/results.json"
python3 -B cobertura.py "$LAB/jvm39" "$LAB/jvm" > "$out/cobertura.json"
cmp "$out/results.json" results.json
cmp "$out/cobertura.json" cobertura.json
for name in primeira segunda; do
    src="$LAB/$name"
    dest="$out/$name"
    mkdir "$dest"
    python3 -B reinicio.py "$src" c5101ec5405fea6d6cb7f1e4f5c04f574ca1e66f > "$dest/reinicio.json"
    python3 -B pares.py "$src" "$dest"
    python3 -B resumo-pares.py "$dest" > "$dest/pares.json"
    python3 -B cenas.py "$src" "$dest"
    python3 -B tela.py "$src" "$dest"
    python3 -B continuidade.py "$src" "$dest" > "$dest/continuidade.json"
    python3 -B conferir-tv.py "$src" > "$dest/ab.csv"
    for script in qualidade recuperacao prolongado contraprova temporizador; do
        python3 -B "$script.py" "$src" > "$dest/$script.json"
    done
    for item in "$dest"/*; do cmp "$item" "$name/$(basename "$item")"; done
done
```

## APK público

Para validar os dois APKs baixados das respectivas pré-releases, a partir desta pasta, use o Android Build Tools 35.0.0. Quando o artefato sem assinatura estiver disponível, acrescente `--unsigned "$UNSIGNED"` para conferir também todas as entradas originais.

```bash
python3 -B conferir.py "$ANDROID_HOME/build-tools/35.0.0" "$C39" "$C40"
```
