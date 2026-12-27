# C42 · Troca de fontes ao vivo na TCL P755

A C42 acrescenta **Verificar antes de trocar** ao diálogo de uma troca manual com a origem saudável. O foco inicial continua em **Manter fonte atual**. A opção de troca direta conserva o comportamento da C41 e pode causar avanço ou repetição. A escolha verificada é opcional e não pausa a transmissão enquanto a consulta está em andamento. Se a cena não for identificada, a origem continua tocando. O caminho de verificação exige HLS compatível no player interno sem túnel. Não interfere em VOD ou recuperação automática.

## Decisão na confirmação

O relógio de 1.600 ms começa na consulta. A escolha verificada exige no mínimo 800 ms restantes para iniciar a leitura do player. A reserva é uma decisão conservadora baseada no intervalo de partida da C41, sem garantia de que o servidor vai responder a tempo. A verificação expirada só pode originar uma consulta nova por ação do espectador. Cada uma consome no máximo 12 pedidos e 2 MiB de corpos lidos. Um diálogo com a consulta inicial e uma nova verificação explícita pode chegar a 24 pedidos e 4 MiB. A leitura normal do player é contabilizada à parte.

A análise pode seguir um mestre HTTPS com uma variante na mesma origem, sem escolher entre rendições. Redirecionamentos, credenciais, parâmetros na URL, cabeçalhos particulares e variantes concorrentes continuam impedindo o uso da prévia. Confirmação de conteúdo exige corpos completos e ordenados. Expiração, alteração ou perda da janela durante a carga ainda podem levar o player ao ponto padrão depois de sair da origem.

**Pular trecho repetido** é manual. Em uma cena comprovada, se a margem não permitir chegar ao instante antigo, o botão pode oferecer um avanço parcial dentro do mesmo segmento comprovado. Exige pelo menos 2 s de ganho e reserva de duas durações-alvo mais 1,5 s. Nunca extrapola para um segmento vizinho sem comprovação. Não há desconto fixo de 42 s.

## Teste na P755

1. Instalar a candidata assinada sobre a C41. Preservar as configurações e os dados. Guardar o diagnóstico anterior antes de limpar apenas os registros de teste.
2. Em ESPN e SporTV do BestCine, testar 01 → 03 → 01 e 03 → 01 → 03. Medir tempo sem imagem, tempo sem áudio e segundos de programa perdidos ou repetidos separadamente.
3. Comparar manter, verificar e trocar diretamente. Uma fonte mantida deve ser registrada como permanência. Confirmar o comportamento ao esperar mais de dois segundos no diálogo e ao cancelar a verificação.
4. Após recuo, conferir se o painel oferece o salto manual. Registrar a posição antes e depois e se alguma imagem provisória apareceu.
5. Anotar rede, hora aproximada e sentido da troca. Não compartilhar tokens, endereços de transmissão ou dados do perfil.

O utilitário local abaixo recebe um diagnóstico de texto pela entrada padrão e resume somente razões conhecidas. As contagens são de eventos. Um pedido pode gerar mais de um evento. A ausência de marcações não prova que uma cena foi preservada.

    python3 -B docs/optimization/tcl-p755/C42/validacao/diagnosticos.py < diagnostico.txt

## Laboratório local

Com Java 17, Bash, Python 3.11 ou superior, os AARs do projeto e a pasta do pacote técnico da C40 contendo Midia, executar na raiz do fork. O ensaio usa apenas um servidor HTTPS de loopback e mídia sintética.

    d=docs/optimization/tcl-p755/C42/validacao/local
    bash "$d/executar.sh" "$PWD" /caminho/para/pacote-c40 --tls
    python3 -B "$d/conferir.py" | cmp - "$d/resumo.json"

A primeira parte repete os 260 casos da C40 e 528 da C41. Os 48 casos HTTPS do segundo passo simulam a decisão de abertura com o orçamento restante. A medição usa o leitor de produção e uma carga local controlada. Não inclui a interface Android. Os 32 casos de cada CSV de controle foram obtidos separadamente com o script da C41 aplicado ao código de cada versão. A comparação Python recalcula o resumo dos CSV preservados. Os tempos de uma nova execução variam com a máquina.
