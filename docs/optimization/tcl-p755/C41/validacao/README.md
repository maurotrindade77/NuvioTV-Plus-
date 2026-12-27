# Conferência da C41

O [relatório](../../RELATORIO-TCL-P755-C41.md) separa os resultados com e sem pré-verificação. As medidas estão em milissegundos. Cada linha em `cenas.csv` corresponde a uma direção da troca. Os arquivos `retornos.csv` e `replica.csv` contêm rodadas independentes do verificador local. As linhas usam as referências históricas de BA e ABA da C40 e controlam os tempos de carga. Não são medições da TV.

## GitHub Actions e Android

Na raiz do repositório com Python 3.11 ou superior, use os artefatos indicados em [artefatos.tsv](artefatos.tsv). A última coluna é a soma do ZIP enviado pelo GitHub. Extraia o conteúdo de `tcl-jvm-tests` em `resultados/jvm/` e os 15 artefatos Android em `resultados/primeira/<nome-do-artefato>/`. A retenção dos artefatos do Actions é temporária.

```sh
d=docs/optimization/tcl-p755/C41/validacao
mkdir -p resultados/revisao
python3 "$d/conferir-testes.py" resultados > resultados/revisao/testes.json
python3 "$d/cenas.py" resultados/primeira resultados/revisao
cmp "$d/testes.json" resultados/revisao/testes.json
cmp "$d/cenas.csv" resultados/revisao/cenas.csv
grep -F 'OK (1 test)' resultados/primeira/tcl-repair-C-audit/repair-C-audit/c41-return.txt
```

Para conferir o APK publicado, use Android Build Tools 35.0.0 e os APKs de controle e da candidata. O argumento opcional `--unsigned` acrescenta a comparação das entradas antes da assinatura.

```sh
python3 "$d/conferir.py" "$ANDROID_HOME/build-tools/35.0.0" C40.apk C41.apk --receipt "$d/recibo.json"
```

## Ensaio local

Use JDK 17, Bash, curl, unzip e o pacote técnico C40 com o diretório `Midia` e os 120 segmentos originais. O script valida as somas dos arquivos, compila o leitor e compara as 260 referências da C40 e os 528 casos da investigação. A opção `--tls` acrescenta 32 ensaios em servidor HTTPS restrito à própria máquina, com certificado temporário. As durações variam. O teste exige que todo destino confirmado corresponda ao esperado e que nenhum corpo corrompido seja aceito.

```sh
bash "$d/local/executar.sh" "$PWD" /caminho/para/pacote-c40 --tls
```

A compilação usa as bibliotecas do projeto e dependências públicas nas versões indicadas no script. Para rodar sem download, defina `JARS` com o caminho absoluto do diretório dos JARs e `MEDIA3_DECODER_AAR` com o caminho absoluto de media3-decoder 1.8.0.
