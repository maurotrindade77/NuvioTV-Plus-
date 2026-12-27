# Como conferir a C42

Os ZIPs originais ficam no GitHub Actions enquanto vigorar a retenção dos artefatos. O arquivo [artefatos.tsv](artefatos.tsv) contém o tamanho e o SHA-256 de cada ZIP desta rodada. Os dados selecionados aqui permitem recalcular as medianas e a simulação HTTPS mesmo depois da expiração dos artefatos. O log original ou XML continua necessário para validar novamente a extração.

## Resultados sem acesso de rede

Na raiz da branch, com Python 3.11 ou superior, sem a opção de suprimir as asserções, executar

    v=docs/optimization/tcl-p755/C42/validacao
    python3 -B "$v/tempos.py" | cmp - "$v/tempos.json"
    python3 -B "$v/local/conferir.py" | cmp - "$v/local/resumo.json"

O CSV cenas contém 98 trocas, incluindo as 10 de retorno1. Não somar esse subconjunto ao total. O arquivo replica contém um segundo ensaio de 72 trocas. O arquivo retorno2 contém as dez novas observações de auditoria. Os ensaios não compartilham a mesma frequência de cenários. Não interpretar uma razão agregada como probabilidade de sucesso em canais reais.

- visual_jump mede em milissegundos a mudança do marcador visual entre o último quadro amostrado antes do comando e o primeiro da nova fonte amostrado a partir do avanço conjunto. Valor negativo indica repetição. A precisão é limitada pela amostragem. O sinal positivo por si só não prova conteúdo perdido.
- joint mede a demora desde o comando até o registro de avanço conjunto, sem incluir interação no diálogo. pre_age e post_age informam a distância temporal das amostras.
- action reproduz o evento de decisão do player. none_recorded indica ausência do evento de alinhamento no trecho. Não prova que houve recusa explícita.
- equiv_tail e safe_min comparam o tempo disponível após a cena com a margem exigida. Campos que simulam outras posições não são comandos enviados ao player.
- get55_to_59_ms mede a diferença entre os primeiros pedidos observados dos segmentos 55 e 59. Não equivale ao tempo de transferência completo nem ao relógio interno da proteção.
- O par é definido pela ordem ACCA ou CAAC, bloco de duas execuções e repetição. A representa a C41 e C representa a C42. A diferença de medianas e a mediana das diferenças entre pares são estimadores distintos.

## Reprocessar os artefatos originais

Extrair os artefatos por nome, mantendo a estrutura de cada diretório. A variável BASE deve apontar para uma pasta local fora do repositório. Os comandos abaixo usam a CLI do GitHub autenticada com acesso de leitura.

    repo=maurotrindade77/NuvioTV-Plus-
    gh run download 52124333330 -R "$repo" -n tcl-jvm-tests -D "$BASE/jvm41"
    gh run download 52153586717 -R "$repo" -n tcl-jvm-tests -D "$BASE/jvm"
    gh run download 52151954714 -R "$repo" -p 'tcl-*' -D "$BASE/primeira"
    gh run download 52154125848 -R "$repo" -p 'tcl-repair-*' -D "$BASE/segunda"
    gh run download 52157600882 -R "$repo" -p 'tcl-repair-*' -D "$BASE/auditoria"
    bash "$v/reproduzir.sh" "$BASE"

Conferir também os APKs com o Android Build Tools 35, apontando BT para o diretório das ferramentas. O último argumento de comparação com o APK sem assinatura é opcional.

    python3 -B "$v/conferir.py" "$BT" "$C41" "$C42" --receipt "$v/recibo.json" --unsigned "$SEM_ASSINATURA"

O recibo compara o APK da candidata com o APK público da C41. Os relatórios do emulador usam FullDebug x86_64. As verificações de identidade e conteúdo do pacote usam FullRelease ARM de 32 bits.
