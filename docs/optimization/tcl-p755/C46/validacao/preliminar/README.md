# Ensaio anterior à correção do teste de DNS

O laboratório 52411202639 da revisão b1b4343f5fa2969c4d97f3a25a5c6bbaace5d184 falhou no teste de interface de DNS com entrada por toque. Os oito trabalhos de reprodução repair passaram. Os resultados deste diretório são somente desses trabalhos e ficam separados da validação para assinatura. O aplicativo em app/src/main e os testes de reprodução são idênticos aos da candidata. A diferença no repositório entre as revisões é o teste de DNS.

Para reproduzir, use o procedimento de cenas.py e tempos.py do diretório superior em uma pasta separada, com o revisoes.py desta pasta e os artefatos tcl-repair-* da execução 52411202639 extraídos em primeira/.
