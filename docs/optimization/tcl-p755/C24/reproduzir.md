# Como reproduzir e auditar

Usar checkout do projeto TV com os pré-requisitos do repositório, JDK 17, SDK e ferramentas Android, pré-compilados verificados e configurações públicas normais do projeto. Não copiar configuração privada para os resultados. A configuração do CI valida a distribuição de referência para os parâmetros públicos, o cliente de coleções e o escopo da assinatura. A revisão de build está em 3e5788fae914596a718e0b497710c404c4ae31cb. A C23 R2 de controle está em 2dd8dd5699ff5ed7f3dd9b85ef04e98368ecb0b2. As rotinas abaixo partem da raiz da árvore. Os scripts de evidência ficam na revisão documental.

```bash
d=docs/optimization/tcl-p755/C24
python3 "$d/inventario.py" 3e5788fae914596a718e0b497710c404c4ae31cb
./gradlew -PtclUnsignedRelease=true :app:testFullDebugUnitTest :app:testFullReleaseUnitTest :app:compileFullDebugAndroidTestKotlin --stacktrace
./gradlew -PtclUnsignedRelease=true :app:testFullReleaseUnitTest --rerun --stacktrace
./gradlew -PtclUnsignedRelease=true :app:assembleFullRelease --stacktrace
```

O empacotamento local acima é apenas para conferir o processo. O artefato de distribuição vem do Actions. O checkout deve conter os objetos Git listados em arvores.csv, incluindo o oficial. O comando de comparação abaixo deve ser executado nas duas árvores, com o mesmo caminho absoluto para o script da revisão documental. Ele compila o componente de rede de cada referência com as dependências do fork. O diretório paridade contém os testes de referência. As linhas PARITY identificam as 12 requisições, WINDOW a matriz do controlador e CPU os pares em memória. O resultado de pressão da CPU é dependente de máquina e aquecimento.

```bash
bash "$d/paridade/rodar.sh" > /tmp/c24-paridade.log
python3 "$d/custo.py"
python3 "$d/campo.py"
tmp=$(mktemp -d)
bash scripts/c17/timeline.sh "$tmp" 135
python3 "$d/marcadores.py" "$tmp" > /tmp/validacao-c24.csv
diff -u "$d/marcadores.csv" /tmp/validacao-c24.csv
python3 "$d/medir.py"
```

Os comandos de custo e métricas usam os CSV e observações já publicados. Para repetir custo com as novas leituras, extrair o trecho após CPU, em cada linha do log e usar o mesmo cabeçalho de custo.csv. FFmpeg, ffprobe, fontes DejaVu e NumPy são necessários para os marcadores. Cada quadro tem um ID em 18 bits a 24.000/1.001 fps. A frequência do tom muda por segmento de 3,003 s e se repete a cada 127 segmentos. Um tom sozinho não identifica o instante de uma sessão inteira. A validação em marcadores.csv usa os trechos 23 e 39. Confirmar as amostras com PTS regravados e as associações adversas de som e imagem.

## Execução nos runners

Na branch nuviotv-tv-p755, verificar primeiro o SHA do checkout e os diffs de produção. O fluxo pr-full-debug-build.yml aceita tcl_android_fixtures_only e tcl_lab_stage. Usar integrated na revisão de produção, as etapas dirigidas e depois os suplementos na revisão com seus respectivos testes. [jobs.csv](jobs.csv) contém o ponto exato de cada execução. A etapa de assinatura exige referência protegida e é separada da compilação. Não repetir publicação para reproduzir o laboratório.

```bash
gh workflow run pr-full-debug-build.yml --ref nuviotv-tv-p755 -f tcl_android_fixtures_only=true -f tcl_lab_stage=integrated
```

Usar segment para fixar o segmento 6, sport para janelas e 404, surface para investigar o vínculo do vídeo após reconstrução, patience para o aviso e a escolha pelo controle, lag para o erro tardio, clock para as lives pareadas, vodclock para os filmes pareados, joint para 404 após a troca e display para o relógio da interface Android. As comparações usam a mesma instrumentação nas duas árvores. As variações X, Y e Z só atuam em cópias descartáveis do runner identificadas pelas condições do laboratório, sem modificar o checkout de assinatura. Não executar em TV com contas pessoais.

## Arquivos e critérios

- Os CSV em UTF-8 usam ponto decimal. A chave inclui etapa, artefato e diretório da execução. A/B representam a C23 com coleta ligada/pausada e C/D a C24 ligada/pausada na rodada integrada. X designa somente a experiência separada. Conferir o campo code de instalacoes.csv. Há medições de verificação da própria suíte, sem par. Não as somar às sessões pareadas.
- Em [observacoes.csv.gz](observacoes.csv.gz) há amostras selecionadas por formato, sem endereços de mídia ou credenciais. [medir.py](medir.py) gera as tabelas derivadas sem acessar a rede. [matrizes.py](matrizes.py) pode reprocessar a coleta primária com o diretório de entrada como argumento. Cada nome de etapa corresponde ao arquivo de número do run, a nome-jobs.json e aos ZIPs extraídos em nome-tcl-laboratório, com os metadados da API em nome-tcl-laboratório.json. Para XML locais usar xml-base, xml-etapa e xml-etapa/testFull* conforme indicado no script. Usar sempre uma cópia das evidências ao regenerar com entradas parciais. Os artefatos temporários do Actions expiram.
- Verificar URLs de execução e jobs com os números de jobs.csv. O caminho é actions/runs/RUN/job/ID no repositório. Para o artefato usar actions/runs/RUN/artifacts/ID. Conferir o digest do ZIP antes de extrair. A confirmação do APK público usa o recibo, o SHA-256 do arquivo inteiro, a assinatura e o hash de cada biblioteca em separado.
- Medianas, desvios absolutos medianos, mínimo, máximo e p95 por posto superior com pelo menos 20 observações estão em metricas.csv. Unidade de tempo em ms salvo indicação. CPU de sessão em ms/s é a diferença de tempo de processo dividida pelo intervalo observado. CPU bruta nas aberturas está em ms por amostra. PSS em KiB. Em blocos.csv os descartes são acumulados por diferenças com proteção de reset. Nas sessões HD o contador é acumulado no aparelho por identidade do decoder. A tendência de PSS compara o último quarto com o primeiro. A latência de despacho para a thread principal não mede o tempo completo até acender um pixel.
- Em retornos.csv e sport-retornos.csv, ausente indica captura útil não observada. A diferença de IDs em tempo de conteúdo inclui o intervalo de amostragem e não equivale a uma contagem exata de cenas perdidas. Valores negativos indicam retorno a uma marca anterior. A contagem de tentativas incorpora mudanças de fonte deliberadas. Separar as operações manuais das reaberturas automáticas. Não somar eventos do carregador, do servidor e do player como falhas independentes.

Para conferir o recebimento, com Python 3.11 ou superior e Android build-tools 35.0.0, executar da raiz depois de baixar o APK. O script consulta também o recibo da C23 e não instala nada.

```bash
python3 docs/optimization/tcl-p755/C24/auditar.py NuvioTV-Plus-TCL-P755-Candidato-24.apk "$ANDROID_HOME/build-tools/35.0.0"
```
