# TCL P755 · roteiro no controle remoto

## Identificação antes do ensaio

1. Na TV, abra **Configurações → Sistema → Sobre**. Anote modelo, versão do Android, atualização de segurança e número da compilação. Em **Apps → NuvioTV Plus**, anote a versão instalada e de onde ela veio, se souber. Se você ainda tiver o APK de origem, indique qual é. A tela e o arquivo antigo são referências. A identidade efetivamente instalada é obtida pelo coletor.
2. Preencha uma linha por cenário. Informe data e hora com fuso, condição de rede (Wi‑Fi ou cabo), player usado e saída (alto-falantes, soundbar ou receiver). Para vídeo, anote formato e modo exibidos pelo app ou pela TV quando disponíveis. O modelo por si só não identifica RAM, ABI ou decoder.
3. Para o passo atual, devolva somente a identificação. Faça os cenários abaixo quando houver um APK e uma instalação de ensaio identificados. Entre pelo fluxo normal com sua própria conta e fontes autorizadas. Devolva apenas o resultado, sem credenciais, tokens, endereços privados de fontes ou imagem de dados da conta.

## Cenários para a rodada autorizada

| Cenário | O que fazer e observar |
|---|---|
| Início e retorno | Abra após o encerramento do processo. Depois, abra novamente pelo launcher e retome após suspensão. Registre qual rodada começou com processo novo, tempo aproximado até responder e se o foco voltou. |
| Home, busca e coleções | Use D-pad rápido em Home e em uma coleção extensa. Abra detalhes, volte, percorra páginas. Faça uma busca, limpe pelo botão e depois repita apagando o último caractere. Confira se resultados antigos reaparecem. |
| Login e sincronização | Entre pelo aplicativo, confirme favoritos, histórico, progresso e preferências, e confira a retomada após sair da Home. Registre apenas sucesso ou erro visível. |
| Sobre e migração | Confira versão, créditos e licenças usando D-pad. Observe a ausência de banners ou funções de atualização do APK. Na rodada pareada com instalação de ensaio compatível, verifique conta, histórico, perfis e preferências antes e depois da atualização. |
| Imagens | Alterne RGB565, saia durante a gravação e verifique a indicação pendente. Valide a aplicação com processo novo e a navegação, cache e bitmaps da Home. Voltar pelo launcher pode manter o processo anterior. |
| Reprodução | Comece com SDR, depois experimente progressivo e HLS ou DASH, usando as engines presentes. Teste play/pause, seek, troca de fonte, áudio e legenda, sair e retomar. Anote se houve frame real, atraso, travamento ou rebuffer. |
| Cadeia audiovisual | Exercite HDR, Dolby Vision, AFR, tunneling, passthrough e ARC/eARC somente quando houver fonte e equipamento adequados. Anote o modo confirmado na TV e no receiver, quando houver. |
| DNS e rede | Confirme a preferência em Ajustes → Rede e rode **Testar DNS Cloudflare**. Abra um vídeo para exercitar a resolução no player. Repita em transição controlada de rede se houver uma segunda conexão disponível. Registre IPv6 somente quando o endereço da conexão DoH tiver sido observado. Um resultado AAAA sozinho comprova apenas o tipo de consulta. |
| Continuidade | Em uma rodada separada, registre seek repetido, troca de episódio, saída para Home e retomada. Anote a fonte por um rótulo neutro (ex.: `HLS SDR 1`). |

## Formato de retorno

```text
TV/modelo:
Android/firmware:
Versão atual e origem do APK, se conhecida:
Revisão/SHA do APK do ensaio, se informado:
Data/hora e fuso:
Rede (Wi-Fi/cabo) e saída de áudio/vídeo:
Cenário | passou / falhou / não executado / inaplicável | observação curta
```

Em caso de falha, acrescente o último passo e o código ou a mensagem exibida. Vídeo ou foto opcionais ajudam a reproduzir foco, travamentos ou o modo audiovisual. Oculte informações da conta e endereços das fontes.
