# Como reproduzir a validação da C43

Revisão de código `3831161c7576073fc2da7b031e07a04524e1e1ed` na branch `nuviotv-tv-p755`. O controle é a tag `tcl-p755-candidato-42`. O commit posterior de documentação não participa dos binários. Os CSVs têm cabeçalho, milissegundos salvo indicação em contrário e ponto decimal. Use Python 3.11 ou superior com as asserções habilitadas.

## Conferência offline na raiz do repositório

    d=docs/optimization/tcl-p755/C43/validacao
    python3 -B "$d/local/conferir.py" | cmp - "$d/local/resumo.json"
    python3 -B "$d/tempos.py" | cmp - "$d/tempos.json"

A comparação das medianas usa o mesmo modo, ordem e repetição em ambos os lados. O deslocamento visual é a diferença entre o último marcador antes do comando e o primeiro após a retomada conjunta do áudio e vídeo. O marcador da primeira superfície aparece em coluna separada. Variações de alguns quadros são esperadas. Os dados `ba`, `aba` e `ba-proof` avulsos não têm o tamanho das séries pareadas.

## Comparação local com a mídia do laboratório

Use a mídia sintética com os 120 arquivos numerados em `$kit/Midia`. Confira a lista de hashes da [C41](../../C41/validacao/local/dados/timeline.sha256). Os scripts criam pastas temporárias, usam JDK 17 e as bibliotecas do próprio repositório. Podem obter as dependências Maven pela rede. Para usar arquivos já presentes, configure `JARS` e `MEDIA3_DECODER_AAR` conforme o script. Use dois checkouts limpos nas tags C42 e C43 e execute os comandos a partir do checkout com a documentação da C43.

    d=docs/optimization/tcl-p755/C43/validacao
    out=$(mktemp -d)
    bash "$d/local/comparar.sh" "$repo42" "$kit" "$out" 42
    bash "$d/local/comparar.sh" "$repo43" "$kit" "$out" 43
    for name in capturas42 voltas42 capturas43 voltas43 fronteira cadencia
    do
        cmp "$out/$name.csv" "$d/local/$name.csv"
    done
    bash docs/optimization/tcl-p755/C42/validacao/local/executar.sh "$repo43" "$kit" --tls

A etapa HTTPS roda em loopback e mede tempo real. A saída após o cabeçalho `mode,round` corresponde ao formato de `local/resultados.csv`. Os tempos podem variar. A verificação histórica de 260 e 528 casos é determinística. O ensaio `Retorno.kt` não reproduz uma TV. Ele executa as rotinas Kotlin reais de captura e de decisão com os mesmos bytes nas duas revisões. O grupo de retorno fica disponível ao simulador de consulta, que aplica a prova antes da leitura completa pelo leitor de destino. A ausência de captura impede essa etapa.

`Cadencia.kt` usa os intervalos de GET da C42 como entradas de um relógio artificial. Avalia também um identificador alterado, mudança de horário, desaparecimento de data, expiração, conteúdo alterado e cancelamento. `Fronteira.kt` verifica o cálculo de uma posição na interface de salto manual sob mudança da publicação, sem emitir comandos a um player. Os 168 negativos incluem ausência de bloco, truncamento, expiração, recarga, conteúdo divergente e modo automático.

## GitHub Actions

O [inventário](artefatos.tsv) identifica cada ZIP por execução, nome, tamanho e SHA-256. A retenção dos artefatos no GitHub é limitada. Para validar a extração novamente, expanda os ZIPs dentro de uma pasta de trabalho independente `$src`. Em `primeira/` mantenha uma pasta por nome de artefato do laboratório. Em `jvm/` e `jvm42/` coloque os XMLs dos respectivos artefatos `tcl-jvm-tests` da candidata e do controle. Use os scripts desta revisão documental.

    d=docs/optimization/tcl-p755/C43/validacao
    out=$(mktemp -d)
    python3 -B "$d/cenas.py" "$src/primeira" "$out"
    cmp "$out/cenas.csv" "$d/cenas.csv"
    cmp "$out/retorno1.csv" "$d/retorno1.csv"
    python3 -B "$d/temporizador.py" "$src/primeira" | cmp - "$d/temporizador.json"
    python3 -B "$d/conferir-testes.py" "$src" | cmp - "$d/testes.json"
    python3 -B "$d/cobertura.py" "$src/jvm42" "$src/jvm" | cmp - "$d/cobertura.json"

O ensaio isolado `C41ReturnAndroidTest` preserva o caso com pré-verificação. `C43ReturnAndroidTest` usa o mesmo ExoPlayer e os corpos 55 a 59 com a posição de início natural, sem sugestão na decisão, e exige 15.322 ms na confirmação ou 9.009 ms no caso vencido. A cadência é injetada no relógio lógico. O laboratório de reprodução completo avalia separadamente os tempos reais do emulador.

## APK

Com os dois APKs públicos e Android Build Tools 35.0.0, confira identidade, assinatura, alinhamento, revisão, bibliotecas nativas e SHA-256. Acrescente `--unsigned CAMINHO` para conferir também as entradas com o artefato anterior à assinatura.

    d=docs/optimization/tcl-p755/C43/validacao
    python3 -B "$d/conferir.py" "$ANDROID_HOME/build-tools/35.0.0" "$apk42" "$apk43" --receipt "$d/recibo.json"

A prova de migração nos emuladores usa o pacote de depuração x86_64. A verificação do pacote ARM32 de distribuição cobre o código de versão crescente e o mesmo certificado. O teste físico sobre a C42 é uma verificação complementar.
