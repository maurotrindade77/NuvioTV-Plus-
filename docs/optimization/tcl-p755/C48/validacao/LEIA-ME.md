# C48 · Evidências e reprodução

O [relatório da C48](../../RELATORIO-TCL-P755-C48.md) apresenta as referências, os dados e as limitações. Os CSV usam ponto decimal e tempos em milissegundos salvo indicação no cabeçalho. As amostras sintéticas não são gravações do aparelho do proprietário.

## Conferência dos arquivos

Use `sha256sum -c SHA256SUMS` nesta pasta. Os índices `android.csv` e `build.csv` listam nome, identificador, tamanho e digest dos artefatos de resultados coletados no GitHub Actions. Os artefatos brutos expiram no GitHub. Cada ZIP de resultados foi conferido antes da extração. Os APKs são conferidos à parte.

## Laboratório

O diretório indicado em LAB deve ter o nome 52568839362 e conter os artefatos extraídos, cada um em subpasta com o próprio nome. OLD aponta para a pasta 52507618180 da C47, com o artefato tcl-android-fixtures extraído. Use Python 3 com as asserções habilitadas. A diferença de nome de um teste do painel é mapeada no comparador porque o comportamento esperado mudou para conferir a expiração sem nova sonda. A matriz de reinícios separada contém os últimos valores de prontidão da coluna inicial por cenário.

```bash
out=$(mktemp -d)
python3 -B cenas.py "$LAB" "$out"
python3 -B tempos.py "$out/cenas.csv" > "$out/tempos.json"
python3 -B vod.py "$LAB" > "$out/vod.csv"
python3 -B interface.py "$OLD/tcl-android-fixtures" "$LAB" > "$out/interface.json"
cmp cenas.csv "$out/cenas.csv"
cmp retorno2.csv "$out/retorno2.csv"
cmp tempos.json "$out/tempos.json"
cmp vod.csv "$out/vod.csv"
```

A coluna cmd_jump refere-se ao conteúdo no instante do comando. A visual_jump usa quadros amostrados e pode divergir da primeira apresentação na tela. Joint é o intervalo até a observação conjunta. Os três grupos de doze são filtrados pela coluna source igual a ACCA ou CAAC. A amostra long e a auditoria audit são independentes desses grupos. Em ab-delayed a fonte foi posicionada previamente com atraso.

## Ensaios com segmentos sintéticos

Execute em uma cópia deste diretório. REPO é o caminho absoluto da árvore da tag tcl-p755-candidato-48. KIT contém Midia com os 120 segmentos conferidos por C41/validacao/local/dados/timeline.sha256. Os scripts usam o executor da C43 e seus requisitos de Kotlin, Java 17 e arquivos AAR. A variável JARS opcional aponta para os JARs enumerados em C43/validacao/local/comparar.sh e MEDIA3_DECODER_AAR para o AAR Media3 decoder 1.8.0.

```bash
tmp=$(mktemp -d)
cp -R . "$tmp/validacao"
bash "$tmp/validacao/ancoras.sh" "$REPO" "$KIT"
bash "$tmp/validacao/matriz/bancada.sh" "$REPO" "$KIT"
cmp ancoras.csv "$tmp/validacao/ancoras.csv"
cmp matriz/ida.csv "$tmp/validacao/matriz/ida.csv"
cmp matriz/volta.csv "$tmp/validacao/matriz/volta.csv"
bash "$REPO/docs/optimization/tcl-p755/C46/validacao/local/rodar.sh" "$REPO" "$KIT" "$tmp/reg"
controle="$PWD/regressao.sha256"
(cd "$tmp/reg" && sha256sum -c "$controle")
```

Na tabela ancoras.csv as referências 17, 18 e 19 são posições de base zero em uma lista de 20 segmentos. Cada sonda é reavaliada em seis deslocamentos. Conte uma vez cada combinação de grupo, posição, referência e cenário para medir as leituras iniciais. Para comparar a validade por deslocamento, use cenario igual a ok e grupo_inteiro igual a true. A matriz separada usa entradas da investigação sobre os comandos da C47. O controle volta-c47.csv usou a referência 17. A C48 calcula a referência no player. A liberação efetiva requer destino_ms preenchido e não apenas a coluna admissao. A tabela de ida preservou o mesmo SHA-256 da investigação.

## Carga da agenda

Na raiz desta pasta, execute `bash agenda/reproduzir.sh "$REPO"`. Defina CP como lista absoluta de JARs, separados por dois-pontos, contendo o compilador e dependências do roteiro acima e os JARs de MockWebServer, JUnit 4.13.2 e Hamcrest usados pelo projeto. O extrato compila o leitor, cache e política de orçamento Kotlin. Para usar o servidor local retira apenas a seleção de DNS do app no construtor HTTP. Os tempos de atualização e as reinicializações do cache são simulados. As requisições a localhost são reais. Não há dados do usuário nem consulta ao guia externo neste ensaio.
