"""Screen samples around the block and variant selection. These are not renderer read positions."""
import sys
from pathlib import Path
from incidentes import read,save,group,key
d=Path(sys.argv[1])
events=group(d)
rows=[]
routes=[]
for x in read(d,'segmentos'):
    trial,case,rep=key(x)
    g=events[key(x)]
    clip=int(x['clip'])
    common=dict(ensaio=trial,caso=case,rodada=rep,bloco=clip)
    def samples(k):
        return [q for q in g if k in q]
    pre=int(x['quadro_inicial'])
    end=int(x['ultimo_quadro'])+1
    stop=int(samples('sportResult')[0]['t'])
    pics=[(int(q['t']),int(q['visual']),q['id']) for q in samples('visual') if int(q['t'])<=stop]
    i=next((i for i,v in enumerate(pics) if v[1]>=pre),None)
    j=next((j for j,v in enumerate(pics) if v[1]>=end),None)
    def ms(n):return round(n*1001/24)
    if i and j:
        # Include last frame observed before block and first frame after it.
        span=pics[i-1:j+1]
        assert all(a[0]<=b[0] for a,b in zip(span,span[1:]))
        extended=[v for v in pics if span[0][0]<=v[0]<=span[-1][0]+1000]
        rows.append(dict(**common,antes=pics[i-1][1],primeira_depois=pics[i][1],apos_bloco=pics[j][1],
            duracao_amostrada_ms=span[-1][0]-span[0][0],avanco_marcador_ms=ms(span[-1][1]-span[0][1]),
            maior_pausa_entre_amostras_ms=max(b[0]-a[0] for a,b in zip(span,span[1:])),
            maior_avanco_entre_amostras_ms=ms(max(b[1]-a[1] for a,b in zip(span,span[1:]))),
            recuos_ate_1s_apos=sum(b[1]<a[1] for a,b in zip(extended,extended[1:])),
            maior_recuo_ate_1s_apos_ms=ms(max([0]+[a[1]-b[1] for a,b in zip(extended,extended[1:])])),
            retornos=sum(b[1]<a[1] for a,b in zip(span,span[1:])),
            amostras_no_trecho=x['amostras_no_trecho'],fatais=x['fatais']))
    if trial not in ('C27-I','C27-O','C27-F') or case in ('hole-absent','hole-fourth'):continue
    fail=samples('sport404')[0]
    first=int(fail['sport404'])
    prev=next(p for p in reversed(pics) if p[0]<=first)
    after=next(p for p in pics if p[0]>=first)
    flags=samples('sportIndependence')
    if trial!='C27-F':
        assert flags and all(q['parsed']==q['advertised']==str(case.startswith('hole-flag')).lower() for q in flags)
    alternate=next((q for q in samples('sportGet') if int(q['sportGet'])>=first and q['route']!=fail['route']),None)
    fatal=int(x['fatal_ms'] or 0)
    primary=next(q for q in samples('sportGet') if q['fail']=='true')
    copies=[q for q in samples('sportGet') if int(q['sportGet'])>=first and q['route']!=fail['route'] and int(q['clip'])==clip and q['fail']=='false']
    good=int(copies[0]['sportGet']) if copies else None
    routes.append(dict(**common,anunciado=flags[0]['advertised'] if flags else '',lido=flags[0]['parsed'] if flags else '',
        atraso_servidor_ms=fail['wait'],primeiro_404_ms=first,reserva_ms=fail['reserve'],
        leitura_visual_anterior_ms=prev[0]-first,relativo_inicio_bloco_precedente_ms=ms(prev[1]-pre+360),
        leitura_visual_seguinte_ms=after[0]-first,relativo_inicio_bloco_precedente_pos_ms=ms(after[1]-pre+360),
        inicio_no_erro=primary['first'],inicio_alternativa=alternate['first'] if alternate else None,
        copia_antes_do_erro_fatal=bool(good and (not fatal or good<fatal)),
        tempo_ate_copia_ms=good-first if good else None,
        primeira_alternativa=alternate['clip'] if alternate else None,
        apos_404_ms=int(alternate['sportGet'])-first if alternate else None,
        antes_de_fatal=bool(alternate and (not fatal or int(alternate['sportGet'])<fatal)),
        alternativa_servida=alternate['fail']=='false' if alternate else None,
        fatais=x['fatais'],amostras_no_trecho=x['amostras_no_trecho']))
save(d,'passagem',rows)
save(d,'variantes',routes)
print(len(rows),'passagens',len(routes),'rotas emuladas')
