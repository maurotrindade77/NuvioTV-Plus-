# Investigação e testes locais

Os exemplos usam dados sintéticos. A referência de produção é o commit `0f57e118f6e3a5b9816285456e9ddbc0df67a770`. Os arquivos locais deste diretório registram reproduções independentes das execuções Android.

| Cenário | Expectativa e resultado inicial | Causa e correção | Prova na C20 |
|---|---|---|---|
| Pausa na TV | Só o período interrompido deve ser afetado. A e B permaneceram com 1, C ficou em 0 | Uma marca era gravada em todas as linhas. A C20 compara a faixa consultada com o início e o fim da pausa e com a cobertura do perfil | `sundayPauseAndMondayBoundary`, `pauseSurvivesProcessAndEndsExactly` e 53.361 combinações em `halfOpenIntervals` |
| Lote da visita 0 | Esperados 10 até 1. A consulta SQL trouxe 0, 10 até 2 com o mesmo horário. Com inícios distintos, trouxe 10 até 1 | A nova inserção recebia uma nova posição. O banco agora reserva a posição na abertura e mantém a ocultação durante a limpeza | `stableOrderAndHiddenVisit` mantém 0 ativa e fecha as demais |
| Fonte elegível | URL sem leituras era marcada como medida | A elegibilidade passou a exigir leitura ou zero comprovado | `urlAloneIsNotEvidence` |
| Rótulo de exibição | A C19 ocultava “A & B” | Separação entre ampersand e padrões técnicos | `safeNames` e `concurrentNetworkAndSessionRate` |
| Dados legados | Preservar totais e histórico sem inferir duração | A migração altera as colunas em transação e limita a incerteza à data de migração | `migrationRollsBackAndReopensTwice`, instalação sobre a C19 e duas aberturas |

## Reprodução

A partir da raiz, rode `python3 docs/optimization/tcl-p755/C20/baseline.py` com a tag C19 presente. O script executa o SQL da C19 em memória. Os dois últimos testes em `baseline.txt` foram executados com a produção da C19 antes das correções. Para comparar o esquema, rode `python3 docs/optimization/tcl-p755/C20/migration.py`. Os arquivos `schema-1.json` e `schema-2.json` são instantâneos antes e depois do DDL, antes de consolidar a visita aberta em onOpen. A aplicação Android também é testada com o SQLite do sistema.

## Primeiras tentativas

- A primeira compilação da instrumentação não localizou `readSubtitleBody` enquanto a função de produção estava sendo extraída. A compilação seguinte incluiu a função.
- Um teste novo usou um deslocamento de `Long.MAX_VALUE` para representar um intervalo aberto e estourou o limite ao somar a data. O teste recebeu o limite absoluto e manteve a asserção de ausência de medição.
- O FFmpeg local não resolveu os fragmentos com o caminho relativo do manifesto DASH. A leitura com o caminho absoluto e a reprodução por servidor HTTP local decodificaram áudio e vídeo. O teste Android usa HTTPS e confiança limitada ao cliente de teste.
