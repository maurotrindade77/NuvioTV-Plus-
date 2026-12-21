# Validação das correções da C26

Os testes exercitam o leitor HLS da revisão [996350387](https://github.com/maurotrindade77/NuvioTV-Plus-/commit/99635038792264bd36172acdc0e35d8827df0571). O código nesta pasta não é empacotado no aplicativo.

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
