"""Counterfactual for an uninterrupted A at speed 1. Only the known test clocks apply."""
from pathlib import Path
import sys
from incidentes import read,save
d=Path(sys.argv[1])
rows=[]
period=15015
for rec in read(d,'identidade'):
    start=int(rec['ordem_ms'])
    tail=int(rec['margem_ms'])
    assert 0<start<period and tail+int(rec['referencia_ms'])==150150
    # In these cases SportServer.origin(true) increases by 5 every 15015 ms.
    until=period-start
    peak=tail+period-until
    first=tail-until
    assert -period<first<0
    def elapsed(t):return tail+period*((start+t)//period)-t
    assert all(elapsed(until+delta)==peak for delta in range(0,5*period,period))
    assert all(elapsed(until+delta-1)==first+1 for delta in range(0,5*period,period))
    assert peak<31500
    rows.append(dict(serie=rec['serie'],ensaio=rec['ensaio'],caso=rec['caso'],parte_ms=period,
        ordem_ms=start,reserva_publicada_ms=tail,ate_publicacao_ms=until,
        deficit_antes_da_proxima_ms=-first,pico_com_A_ativo_ms=peak,
        pico_com_A_ativo_segunda_lista_ms=elapsed(until+period),
        margem_alvo_congelado_primeira_ms=tail+period,
        margem_alvo_congelado_segunda_ms=tail+2*period))
assert len(rows)==7
save(d,'margens',rows)
print('7 controles • margem máxima teórica com A em avanço a 1×',min(r['pico_com_A_ativo_ms'] for r in rows),max(r['pico_com_A_ativo_ms'] for r in rows))
