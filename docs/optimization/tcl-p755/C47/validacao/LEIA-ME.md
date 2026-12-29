# C47 · Validação de continuidade e busca

O código sob teste é `460574a0431c7ee7d79cec2e2cb649e9f1af76cd`. A referência instalada é a C46, código `91d8d823ab1ed9ff82aaf10fa9abd8ff2929ea10`. Estes resultados são de bancada.

## Reprodução

A partir da raiz do projeto, com as mídias sintéticas e dependências descritas na [validação C46](../../C46/validacao/README.md), executar em diretório de saída separado.

```bash
raiz="$PWD"
dir="$raiz/docs/optimization/tcl-p755"
bash "$dir/C46/validacao/local/rodar.sh" "$raiz" "$KIT" "$OUT"
(cd "$OUT" && sha256sum -c "$dir/C47/validacao/regressao.sha256")
```

- Os 24 alvos históricos coincidiram exatamente. Os arquivos de âncoras, bancada, reexecução, repetição, transporte e janelas coincidiram byte a byte com o controle histórico.
- Nas 224 combinações de tempo, contexto e posição, houve 12 aberturas autorizadas e 212 bloqueios nos dois fluxos simulados. Mudou o motivo de 16 bloqueios. O observador agora registra a perda da janela imediatamente, em vez de aguardar a resolução posterior. Foram 12 casos antes classificados como UNPROVEN e quatro como EXPIRED. Nenhum bloqueio virou autorização.
- A matriz complementar da transferência produziu os mesmos 780 registros de ida e 60 de retorno. A equivalência com a referência preserva inclusive as limitações que existem quando faltam bytes comuns ou reserva suficiente. Não se pode inferir, dessa matriz, o número de quadros repetidos em uma televisão.

## Canais

A Biblioteca projeta os favoritos do armazenamento local de TV de cada perfil. Os tipos de vídeo preservam o identificador original do add-on. O tipo genérico tv em metadados de série não basta para identificar um canal. A vinculação de itens antigos exige escolha explícita e origem conhecida. O histórico de visitas é independente.

A aba Busca reúne a página aberta, até 2.000 canais visitados em memória, favoritos e recentes. Os resultados remotos exigem uma consulta explícita a um catálogo compatível. Editar o texto cancela a busca anterior. A paginação de busca também depende de ação do usuário.

O arquivo Busca.kt é um recorte Kotlin das funções de indexação e pesquisa local desta revisão com entradas sintéticas. Compilar como programa isolado em Java 17. São 5.000 favoritos e 2.000 entradas visitadas, dez aquecimentos e 60 amostras por operação. A rodada em busca-sob-carga.csv ocorreu durante codificação de vídeo e outras bancadas na mesma máquina. Os tempos estão em microssegundos e incluem pausas da JVM. Não representam a latência do controle ou da composição na TV. O índice é construído fora da thread de interface e reaproveitado ao digitar.

## Pontos para a TCL P755

Verificar as duas direções de troca com e sem comprovação. Conferir o áudio anterior à primeira imagem, a mensagem de interrupção, a volta explícita e o salto manual. Na Biblioteca, validar origens diferentes com título igual, remoção do último favorito e retorno do foco. Comparar a preparação do mesmo arquivo 4K em início e retomada. Salvar o log com a versão e os marcos de preparação, primeira imagem e reprodução.
