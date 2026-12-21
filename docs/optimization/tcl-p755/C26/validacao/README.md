# Validação das correções da C26

Os testes exercitam o leitor HLS da revisão [afc8795d1](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/afc8795d194c8cdeaa3dc31ee0284237a2ab85f2). O código nesta pasta não é empacotado no aplicativo.

## Reprodução local

Na raiz da árvore TV, com JDK 17, ambiente Android configurado, FFmpeg, Python 3.11+, NumPy e um diretório de saída novo, execute

```sh
bash docs/optimization/tcl-p755/C26/validacao/lab/reproduzir.sh /tmp/controle-c26
```

Para repetir com os bytes originais, passe como segundo argumento o ZIP `timeline` do [Actions 50673377763](https://github.com/maurotrindade77/NuvioTV-Plus-/actions/runs/50673377763), enquanto estiver disponível. O script valida o SHA-256 antes da extração. Sem o ZIP, a mídia de teste é codificada novamente e os hashes podem mudar.

A bancada usa o cliente HTTP do aplicativo e um servidor em loopback. As amostras da reserva de mídia e as atualizações do manifesto são controladas pelo teste. O arquivo `prova.csv` contém a decisão e a duração de cada experimento. A contagem de pedidos de troca cobre a leitura do bloco de destino. Os dados de origem foram carregados antes. O arquivo `decodificacao.csv` confere cada trecho recuperado com os bytes de referência e mede o vídeo numerado e os tons AAC com FFmpeg.

As contraprovas incluem a ausência de um bloco em todas as tentativas, a resposta de 404 com atraso de 9,855 s, uma edição de áudio com o mesmo tamanho em bytes, a presença de um prefixo não recebido na primeira fonte e o veto ao posicionamento com pouca mídia disponível até o fim da janela.

## Android TV

A suíte `repair` testa a C25 e a C26 com o mesmo servidor e também verifica a atualização de perfis sintéticos. A suíte `display` mede tempo e imagens na tela, inclusive com um alvo temporal forçado pelo teste. Esse alvo só existe na instrumentação. O sucesso da coleta ainda requer inspeção dos erros, das transições e da progressão do áudio e do vídeo.

A prova local também inicia o GET do destino antes da notificação da primeira playlist. No primeiro caso a notificação chega 25 ms após o servidor receber o pedido. No segundo, só depois da leitura completa. A prova exige que os bytes cheguem intactos nos dois casos e que apenas o primeiro autorize a busca.

### Reprocessamento dos artefatos

Com o arquivo `data/acoes.json` do relatório de entrega, Python 3.11+ e acesso aos artefatos via GitHub CLI, execute na raiz do repositório

```sh
python3 docs/optimization/tcl-p755/C26/validacao/lab/artefatos.py /tmp/c26-android
```

Isso baixa apenas os artefatos de teste, confere os identificadores, as revisões e os resumos SHA-256 e recalcula as tabelas. Os ZIPs do Actions têm retenção limitada. Os CSVs de eventos sintéticos permanecem no repositório. A suíte de diagnóstico `overlap` usa uma cópia temporária com registros adicionais e não participa da assinatura.

### Verificação local do arquivo distribuído

Dispondo do JDK 17 e do Android SDK com Build Tools 35, use o script de conferência com o APK baixado e opcionalmente a cópia da C25.

```sh
python3 docs/optimization/tcl-p755/C26/validacao/lab/conferir-apk.py \
  "$ANDROID_HOME/build-tools/35.0.0" NuvioTV-Plus-TCL-P755-Candidato-26.apk \
  --c25 NuvioTV-Plus-TCL-P755-Candidato-25.apk
```

A conferência lê os recibos de referência em `data`, executa `aapt2`, `apksigner` e `zipalign` e compara os resumos dos ELF nativos. Ela não instala arquivos na televisão. Para reprocessar os testes de reprodução, `relacionar.py` calcula a diferença entre o conteúdo de referência, o relógio da nova janela e as imagens antes e depois da entrada no estado ativo. O comparativo longo foi realizado na revisão intermediária. Os casos de continuidade e migração da revisão final usam a mesma execução, com artefatos separados.
