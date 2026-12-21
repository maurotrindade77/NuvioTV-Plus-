"""Offline TS equivalence study. Never opens a real channel or reads user data."""
import sys,re,csv,hashlib
from pathlib import Path
from collections import defaultdict
from dataclasses import dataclass

def digest(raw):
    return hashlib.sha256(raw).digest()

@dataclass(frozen=True)
class Piece:
    start:int
    duration:int
    count:int
    signature:bytes

def piece(start,raw):
    return Piece(start,3003,len(raw),digest(raw))

def locate(old,at,blocks):
    """Infer the position from anonymous A digests and B response bytes.
    Times are local, each in its own window. No channel time, URL or fixture ID.
    Restricted to clear TS, exact 3.003 / 15.015 s regrouping in this experiment.
    """
    if len({x.signature for x in old})!=len(old): return None
    hits=[]
    for i in range(len(old)-2):
        group=old[i:i+3]
        if not (group[0].start <= at < group[-1].start+group[-1].duration): continue
        if any(p.start+p.duration!=q.start for p,q in zip(group,group[1:])): continue
        total=sum(p.duration for p in group)
        for position,duration,raw in blocks:
            if duration!=15015 or len(raw)%188 or len(raw)>16*1024*1024: continue
            offset=len(raw)-sum(p.count for p in group)
            if offset<188 or offset%188:continue
            for p in group:
                if raw[offset]!=0x47 or digest(memoryview(raw)[offset:offset+p.count])!=p.signature:break
                offset+=p.count
            else:
                hits.append(position+duration-total+(at-group[0].start))
    return hits[0] if len(hits)==1 else None

def load(path):
    with path.open() as f:return list(csv.DictReader(f))

def save(out,name,rows):
    with (out/name).open('w') as f:
        w=csv.DictWriter(f,list(rows[0]),lineterminator='\n')
        w.writeheader()
        w.writerows(rows)

def mutate(raw,pid):
    # Mutate one payload byte in an audio or video packet. Not a decoder test.
    b=bytearray(raw)
    for i in range(len(b)//376*188,len(b),188):
        assert b[i]==0x47
        if (int.from_bytes(b[i+1:i+3],'big')&8191)==pid and (b[i+3]&48)==16:
            b[i+143]^=1
            return bytes(b)
    raise ValueError(pid)

def test(media):
    five=b''.join(media[i] for i in range(65,70))
    old=[piece((i-52)*3003,media[i]) for i in range(67,72)]
    def run(case,observed,block,expect,at=51165):
        value=locate(observed,at,block)
        assert value==expect,(case,value,expect)
        return dict(caso=case,alvo_obtido_ms=value,referencia_ms=expect,decisao='coincide' if value is not None else 'rejeitar')
    def candidate(data,start=135135):return (start,15015,data)
    b=[candidate(five)]
    checks=[
        run('completo',old,b,147261),
        run('atual_na_penultima_parte',old,b,146136,at=50040),
        run('nova_janela',old,[candidate(five,120120)],132246),
        run('audio_divergente',old,[candidate(mutate(five,257))],None),
        run('video_divergente',old,[candidate(mutate(five,256))],None),
        run('sem_ultimo_pacote',old,[candidate(five[:-188])],None),
        run('um_byte_pendente',old,[candidate(five[:-1])],None),
        run('sem_vizinho',old[1:],b,None),
        run('lacuna_em_A',old[:1]+old[2:],b,None),
        run('bloco_duplicado_em_B',old,b+[candidate(five,120120)],None),
        run('parte_duplicada_em_A',old+[piece(60060,media[67])],b,None),
        run('duracao_divergente',old,[(135135,15000,five)],None),
        run('cena_fora_da_prova',old,b,None,at=55000),
        run('outra_cena',old,[candidate(b''.join(media[i] for i in range(60,65)))],None),
        run('prefixo_nao_verificado',old,[candidate(media[40]+media[41]+five[len(media[65])+len(media[66]):])],147261)
    ]
    return checks

def verify(base,media,out,phase):
    events=defaultdict(list)
    def key(r):return r['ensaio'],r['caso'],r['rodada']
    for r in load(base/'eventos.csv'):
        events[key(r)].append(dict(re.findall(r'(\w+)=([^ ]+)',r['dado'])))
    results=[]
    for s in load(base/'trocas.csv'):
        trial,case,rep=key(s)
        if not trial.startswith('C27') or case not in ['joint-healthy','ab-edge-single','ab-explicit']:continue
        group=events[key(s)]
        sw,=[r for r in group if 'sportSwitch' in r]
        get=[r for r in group if 'sportGet' in r and r['fail']=='false']
        early=int(sw['sportSwitch'])
        ready=early+int(s['ativo_apos_ms'])
        tick=[r for r in group if 'sportTick' in r and int(r['sportTick'])<=early and r['step']=='1'][-1]
        # Fixture indices only reconstruct payloads and local playlist coordinates.
        # Duplicated requests are not additional source parts.
        one=sorted({int(q['clip']) for q in get if q['step']=='1' and int(q['sportGet'])<early})
        old=[piece((i-int(tick['seq']))*3003,media[i]) for i in one]
        at=int(sw['proposed'])
        chosen=[r for r in get if r['step']=='5' and early<=int(r['sportGet'])<=ready]
        starts=sorted(set(int(q['clip']) for q in chosen))
        start=int(s['inicio_B'])
        blocks=[(j*3003-start,15015,b''.join(media[i] for i in range(j,j+5))) for j in starts]
        found=locate(old,at,blocks)
        # Only here use the synthetic generator's reference as an external check.
        truth=int(sw['absolute'])-int(sw['old'])+at-start
        if found is not None: assert found==truth,(key(s),found,truth)
        first=next((int(q['sportGet'])-early for q in get if q['step']=='5' and int(q['first'])*3003>start),None)
        results.append(dict(serie=phase,ensaio=trial,caso=case,rodada=rep,ordem_ms=early,
            partes_A=' '.join(map(str,one)),blocos_B=' '.join(map(str,starts)),
            rotas_B=' '.join(sorted(set(x['route'] for x in chosen))),
            padrao_ms=s['padrao_ms'],posicao_no_comando_ms=at,calculado_ms=found,
            referencia_ms=truth,desvio_ativo_ms=s['erro_ativo_ms'],margem_ms=150150-truth,
            primeira_carga_na_nova_janela_ms=first))
    return results

if __name__=='__main__':
    root,folder,out=map(Path,sys.argv[1:4])
    ledger=(folder/'timeline.sha256').read_bytes()
    expected='39c10e4017b6fabc386febb703b0d7f0ed3840a628af8f271c66e9db8b0765b1'
    assert digest(ledger).hex()==expected
    for line in ledger.decode().splitlines():
        ref,name=line.split()
        assert digest((folder/name).read_bytes()).hex()==ref
    media={i:(folder/('%05d.ts'%i)).read_bytes() for i in range(120)}
    checks=test(media)
    save(out,'contraprovas.csv',checks)
    data=verify(root,media,out,'C27')
    assert len(data)==3
    if (out/'trocas.csv').exists(): data+=verify(out,media,out,'C28')
    save(out,'identidade.csv',data)
    print(len(checks),'controles,',sum(x['calculado_ms'] is not None for x in data),'de',len(data),'posições exatas na reconstrução')
