# C41 · Trocas HLS na TCL P755

Base de controle C40 em `c5101ec5405fea6d6cb7f1e4f5c04f574ca1e66f`. A C41 usa o código 1126 do pacote Full. A hipótese de trabalho vem das trocas sintéticas BA e ABA da [C40](../RELATORIO-TCL-P755-C40.md). O leitor podia começar perto do ao vivo, depois dos cinco segmentos da cena procurada. O recuo na ida tem outra causa possível, a ausência de reserva depois da cena.

## Retorno

1. O observador acompanha cada publicação da linha do tempo no carregador do Media3. Ao concluir um corpo, confere a geração, o recurso, a sequência, a descontinuidade e a duração. Descarta leituras incompletas e parciais.
2. Uma troca manual com pré-verificação válida pode começar a ler no primeiro segmento do grupo. A regra vale para uma variante TS clara e uma única janela ao vivo dinâmica e navegável, sem túnel e sem posição explícita. Preserva a posição padrão publicada pelo Media3.
3. O período retém as amostras de áudio e vídeo enquanto o player lê os corpos em ordem. Exige tamanho e SHA-256 do grupo completo. Uma única descontinuidade posiciona a reprodução na cena confirmada ou na posição padrão. Os relógios TS servem para localizar candidatos. Um prefixo só pode eliminar alternativas.
4. Se a publicação avançar, a parte mantida precisa coincidir, o grupo inteiro precisa permanecer disponível e toda nova alternativa deve poder ser excluída. Recalcula a posição relativa à janela corrente, incluindo o deslocamento no período.
5. A atualização não prolonga os 1.600 ms originais. Expiração, alteração ou ambiguidade impedem o alinhamento. Uma busca explícita prevalece. O callback READY consome a decisão do período uma única vez.

## Ida e observação

6. Em uma troca manual ao vivo sem alinhamento imediato, o painel Fontes pode oferecer **Pular trecho repetido**. O comando depende de conteúdo confirmado, pelo menos 2 s à frente e margem de duas durações alvo mais 1,5 s. A opção expira em até 60 s e é revalidada ao pressionar. Sem ajuste automático tardio.
7. Nos eventos de troca, comparar `mode`, `evidence`, `reverse`, `open`, `slide`, `revisions`, `bodies`, `rejected` e `capture`. O evento `REPEAT USER` identifica um salto aceito pelo usuário. Não gravar URLs nem a mídia.

Mantidos os limites de consulta, o buffer, a memória nativa, o DNS, a recuperação da mesma fonte antes do fallback e os caminhos de VOD. Sem sobreposição demonstrável, as fontes podem exibir cenas diferentes. O aviso e a opção de retorno continuam disponíveis.

## Conferência

- Rodar `:app:testFullDebugUnitTest` e `:app:testFullReleaseUnitTest` com as classes C40PlaybackTest e C41PlaybackTest.
- No laboratório Android, `repair-C-audit` executa também C41ReturnAndroidTest, isolado depois das medições, com TS locais. Espera 55 a 59 nas primeiras cinco cargas. O alvo é 15.322 ms. Ao expirar na quinta carga o destino deve ser o padrão ao vivo.
- Na P755 física, comparar ida, volta e ida seguida de volta com a mesma programação. Registrar o primeiro áudio e a primeira imagem, além do motivo da decisão. Repetir após pausa e busca manual. O diagnóstico interno por si só não comprova a cena exibida.

[Resultados da C41 e limitações](../RELATORIO-TCL-P755-C41.md) · [Dados e reprodução](validacao/README.md)
