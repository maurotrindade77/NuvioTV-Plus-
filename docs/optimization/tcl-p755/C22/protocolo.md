# Critérios fixados antes dos resultados da candidata

Controle de produção b45d8c4d21190266155b19e99940cd7caaaf7704. Usar os mesmos dados sintéticos e a mesma instrumentação para os pares. Manter os rótulos dos blocos e separar medição de consumo ativa e pausada. Não combinar emulador e TV.

Nos blocos históricos C da C21, CPU de 87,286 a 197,609 (mediana 97,595), PSS de 389257,5 a 391195,5 KiB (mediana 389910,5), zero pausas e 0 a 1 descarte. Usar como sinais para investigação diferença de medianas de PSS acima de 2048 KiB e de CPU acima de 10,309 pontos (mediana menos mínimo). Reter extremos e repetir se o ruído impedir a interpretação. Para abertura, foco, tempo de retorno e descartes, comparar com o intervalo observado nas repetições do controle do mesmo cenário. Piora além da amplitude do controle exige investigação. Se faltar repetição ou a medição for indireta, resultado inconclusivo. Só calcular p95 a partir de 20 observações comparáveis.

Tolerância zero para nova pausa em controle saudável, ação obsoleta, comando perdido, salto técnico silencioso, resposta de intervalo incorreta aceita, vazamento ou mistura de perfis. Não promover recuperação nova por suspeita. A ultrapassagem visual parte da primeira imagem da primeira reabertura. Contadores do decodificador não demonstram som audível ou sincronismo labial.
