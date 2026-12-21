"""Contraprova do relógio e do material já recebido antes de uma troca."""
from pathlib import Path
from subprocess import check_output as cmd
import csv,re,hashlib,json
def rows(f):return list(csv.DictReader(open(f)))
def save(name,data):
    with open('dados/'+name,'w') as f:
        w=csv.DictWriter(f,list(data[0]),lineterminator='\n')
        w.writeheader();w.writerows(data)
def parse(s):return dict(re.findall(r'(\w+)=([^ ]+)',s))
raw=rows('c25/eventos.csv')
def events(name):return [parse(r['dado']) for r in raw if r['versao']=='C25' and r['caso']==name]
def packets(f):
    raw=cmd(['ffprobe','-v','error','-show_packets','-show_data_hash','sha256','-show_entries','packet=stream_index,pts,data_hash','-of','json',f])
    data=json.loads(raw)['packets']
    return [[(int(p['pts']),p['data_hash']) for p in data if p['stream_index']==k] for k in [0,1]]
def digest(v):
    return hashlib.sha256(json.dumps(v,separators=(',',':')).encode()).hexdigest()
def clip(i):return Path('media/%05d.ts'%i)
# An uncut reference from single segments. B uses the same programme repacked in groups of five clips.
single=[packets(clip(i)) for i in range(55,70)]
groups=[packets(f'grupo{i}.ts') for i in (55,60,65)]
a=[[x for g in single for x in g[k]] for k in (0,1)]
b=[[x for g in groups for x in g[k]] for k in (0,1)]
table=[];risks=[]
for c in rows('dados/cortes.csv'):
    case=c['caso']; events0=events(case)
    before=int(c['anterior'])
    ia=before+1-3960
    ib=int(c['proximo_offline'])-3960
    assert 0<ia<len(a[0]) and 0<ib<len(b[0])
    tA=a[0][ia][0]; tB=b[0][ib][0]
    # Keep whole AAC packets: the packet spanning the cut belongs to A.
    atA=next(i for i,s in enumerate(a[1]) if s[0]>=tA)
    atB=next(i for i,s in enumerate(b[1]) if s[0]>=tB)
    for k,j,l in [(0,ia,ib),(1,atA,atB)]:
        merged=a[k][:j]+[(p+tA-tB,h) for p,h in b[k][l:]]
        assert merged==a[k]
        assert all(s1[0]<s2[0] for s1,s2 in zip(merged,merged[1:]))
        table.append(dict(caso=case,fluxo=('video','audio')[k],amostras_A=j,amostras_B=len(b[k])-l,
             intervalo_ticks=merged[j][0]-merged[j-1][0],sha_referencia=digest(a[k]),sha_juncao=digest(merged)))
    sw=next(int(e['sportSwitch']) for e in events0 if 'sportSwitch' in e)
    last=[e for e in events0 if 'sportTick' in e and int(e['sportTick'])<=sw][-1]
    deadline=int(last['sportTick'])+min(int(last['ahead']),int(last['total']))
    first=int(c['primeiro_quadro_B']); next_get=int(c['proximo_get_B'])
    for extra in [0,250,750,1000,1500,2500]:
        # No additional downloads by A. B can use only the announced groups;
        # allow an explicit download+preparation delay after each request.
        start=max(first,int(c['inicio_get_alvo'])+extra)
        gap=max(0,next_get+extra-(start+int(c['cauda_ms'])))
        slack=deadline-(next_get+extra)
        risks.append(dict(caso=case,custo_ms=extra,entrada_B_ms=start,
          carencia_antes_de_repor_ms=gap,limite_A_sem_novos_GETs=deadline,
          saldo_A_ate_proximo_bloco_B_ms=slack))
save('juncao.csv',table);save('reserva.csv',risks)
# The 404 remained in a refreshed playlist. How much of the observed buffer
# was still available? A content reference is deliberately not inferred here.
history=[]
for f in ('eventos','intermediaria'):
    for version in ('C24','C25'):
        e=[parse(i['dado']) for i in rows('c25/'+f+'.csv') if i['versao']==version and i['caso']=='persistent']
        m=[i for i in e if 'sport404' in i]
        fatals=[int(i['sportFatal']) for i in e if 'sportFatal' in i]
        when=int(m[0]['sport404']); n=int(m[0]['clip'])
        before=[i for i in m if int(i['sport404'])<fatals[0]]
        fresh=[i for i in e if 'sportList' in i and int(before[-1]['sport404'])<int(i['sportList'])<fatals[0]]
        seen=[i for i in fresh if n in range(int(i['first']),int(i['last'])+1,5)]
        history.append(dict(fonte=f,versao=version,primeiro_ms=when,clip=n,reserva_inicial=int(m[0]['reserve']),
         respostas_antes_fatal=len(before),lista_renovada_ms=seen[0]['sportList'] if seen else '',
         reserva_renovacao=seen[0]['reserve'] if seen else '',primeiro_fatal=fatals[0],
         tempo_restante=int(fatals[0])-int(seen[0]['sportList']) if seen else '',
         depois_de_zerar=len(m)-len(before)))
save('historico.csv',history)
print('Juncao por pacotes conferida em',len(table),'fluxos. Simulacoes de reserva',len(risks))
