"""Alinhamento offline. Os marcadores de conteúdo só entram na verificação dos resultados."""
from pathlib import Path
from subprocess import check_output,run
from functools import lru_cache
from collections import namedtuple
import csv, re, json, hashlib, time, numpy as np

root=Path('dados')
def rows(path):return list(csv.DictReader(open(path)))
def save(name,data):
    with (root/name).open('w') as f:
        w=csv.DictWriter(f,list(data[0]),lineterminator='\n')
        w.writeheader();w.writerows(data)
def parse(s):return dict(re.findall(r'(\w+)=([^ ]+)',s))
def events(path,scenario,version='C25'):
    return [parse(i['dado']) for i in rows('c25/'+path+'.csv') if i['versao']==version and i['caso']==scenario]
def ts(n):return Path('media/%05d.ts'%n)
def group(name,first,count):
    dest=Path(name+'.ts')
    dest.write_bytes(b''.join(ts(i).read_bytes() for i in range(first,first+count)))
    return dest
def ff(src,*args):
    return check_output(['ffmpeg','-nostdin','-v','error','-threads','1','-i',str(src),*args])
def markers(file):
    raw=ff(file,'-an','-vf','crop=1560:8:224:784,scale=195:1','-pix_fmt','gray','-f','rawvideo','-')
    a=np.frombuffer(raw,dtype='uint8').reshape(-1,195)
    assert np.all(a[:,6]>170)
    return (a[:,16:196:10]>160).astype('int64')@(1<<np.arange(18))
def sound(file):
    result=[]
    for j in range(5):
        raw=ff(file,'-ss',str(.75+j*3.003),'-t','1','-map','0:a:0','-f','s16le','-ar','48000','-ac','1','-')
        samples=np.frombuffer(raw,dtype='<i2')
        peak=np.argmax(abs(np.fft.rfft(samples)))*48000/len(samples)
        assert len(samples)>47980 and abs(peak-round(peak/10)*10)<3
        result.append(round((peak-350)/10))
    return result
def avproof():
    table=[]
    for k,first in [('vivo',70),('filme',20),('serie',35),('tardio',70),('som',70)]:
        path=Path('som.ts') if k=='som' else Path('recebidos',k+'.ts')
        data=path.read_bytes()
        ref=b''.join(ts(i).read_bytes() for i in range(first,first+5))
        pic=markers(path); au=sound(path)
        assert len(pic)==360 and np.all(np.diff(pic)==1) and pic[0]==first*72
        expected=first if k!='som' else 65
        assert au==list(range(expected,expected+5)) and (data==ref)==(k!='som')
        table.append(dict(caso=k,bytes=len(data),sha256=hashlib.sha256(data).hexdigest(),igual=data==ref,
          de=pic[0],ate=pic[-1],quadros=len(pic),som=' '.join(map(str,au)),desvio_audio_ms=(au[0]-first)*3003))
    save('decodificacao.csv',table)

Part=namedtuple('Part','v a sync rate')
@lru_cache(None)
def probe(path):
    data=json.loads(check_output(['ffprobe','-v','error','-show_packets','-show_streams','-show_data_hash','sha256',
       '-show_entries','stream=index,codec_name,width,height,sample_rate,channels:packet=stream_index,pts,flags,data_hash','-of','json',str(path)]))
    v=[p for p in data['packets'] if p['stream_index']==0]
    a=[p for p in data['packets'] if p['stream_index']==1]
    assert len(v)>0 and len(a)>0
    # Keep independently sampled A/V clocks, stripped of the original transport time origin.
    base=int(v[0]['pts'])
    stream=tuple(tuple(s.get(k) for k in ('codec_name','width','height','sample_rate','channels')) for s in data['streams'])
    return Part([p['data_hash'] for p in v],[(int(p['pts'])-base,p['data_hash']) for p in a],
                [i for i,p in enumerate(v) if 'K' in p['flags']],stream)
def concat(parts):
    v=[];a=[];keys=[]
    for p in parts:
        assert p.rate==parts[0].rate
        keys.extend(k+len(v) for k in p.sync)
        a.extend((t+round(len(v)*3753.75),h) for t,h in p.a)
        v.extend(p.v)
    return Part(v,a,keys,parts[0].rate)
def find(needle,hay):
    return [i for i in range(len(hay)-len(needle)+1) if hay[i]==needle[0] and hay[i:i+len(needle)]==needle]
def match(old,new,cut):
    # cut = index of the FIRST unshown picture in the OLD buffer.
    # No filenames, segment IDs, absolute PTS, program dates or marker pixels are inputs.
    if old.rate!=new.rate:return 'formato',None
    if cut<36 or cut+24>len(old.v):return 'sem_contexto',None
    sig=old.v[cut-36:cut+24]
    matches=find(sig,new.v)
    if not matches:return 'sem_video',None
    if len(matches)!=1:return 'ambiguo',None
    at=matches[0]+36
    t=round(cut*3753.75)
    sound=[(x,h) for x,h in old.a if t-135000<=x<t+90000]
    if len(sound)<100:return 'sem_audio',None
    ac=find([h for _,h in sound],[h for _,h in new.a])
    if len(ac)!=1:return 'som_divergente',None
    delta=new.a[ac[0]][0]-sound[0][0]
    if abs(delta-round((at-cut)*3753.75))>2:return 'fora_de_sincronia',None
    return 'unico',at

def switch():
    a=[ts(i) for i in range(55,72)]
    A=concat([probe(i) for i in a])
    # The destination is the three fifteen-second groups actually requested in C25.
    bs=[group('grupo'+str(i),i,5) for i in (55,60,65,70)]
    B=concat([probe(i) for i in bs[:3]])
    ids=np.concatenate([markers(i) for i in bs[:3]])
    assert list(ids)==list(range(3960,5040))
    controls=[];trans=[]
    for name in ['joint-healthy','ab-delayed']:
        ev=events('eventos',name)
        sw,=[x for x in ev if 'sportSwitch' in x]
        when=int(sw['sportSwitch'])
        before=[x for x in ev if 'visual' in x and int(x['t'])<when][-1]
        after=next(x for x in ev if 'visual' in x and int(x['t'])>when)
        cut=int(before['visual'])+1-55*72
        old=A if name=='ab-delayed' else concat([probe(ts(i)) for i in range(67,72)])
        begin=55 if name=='ab-delayed' else 67
        offset=cut-(begin-55)*72
        # Verify precisely which segments were observed in A and B during the trace.
        got={int(x['clip']) for x in ev if 'sportGet' in x and int(x['sportGet'])<when and x['step']=='1' and x['fail']=='false'}
        assert set(range(begin,72)).issubset(got)
        bgets={int(x['clip']):int(x['sportGet']) for x in ev if 'sportGet' in x and x['step']=='5' and x['fail']=='false'}
        assert {55,60,65,70}.issubset(bgets)
        reason,at=match(old,B,offset)
        assert reason=='unico' and ids[at]==int(before['visual'])+1
        key=max(k for k in B.sync if k<=at)
        # Feed from the preceding random access point and discard decoded preroll.
        clip=55+key//72
        dec=markers(ts(clip))
        assert dec[at-key]==ids[at]
        left=round((len(B.v)-at)*1001/24)
        t0=int(after['t'])
        t_get=bgets[55+(at//360)*5]
        till=bgets[70]-t0
        trans.append(dict(caso=name,anterior=before['visual'],posterior_real=after['visual'],proximo_offline=ids[at],
            salto_C25_ms=round((int(after['visual'])-int(before['visual']))*1001/24),
            erro_offline_quadros=int(ids[at])-int(before['visual'])-1,pre_roll_quadros=at-key,
            idade_marcador_ms=when-int(before['t']),diferenca_relogio_ms=round(int(sw['absolute'])-ids[at]*1001/24),
            posicao_na_janela_ms=round((at+35*72)*1001/24),inicio_get_alvo=t_get,
            primeiro_quadro_B=t0,cauda_ms=left,proximo_get_B=bgets[70],ate_get_ms=till,
            margem_hipotetica_ms=left-till,bytes_tres_blocos=sum(i.stat().st_size for i in bs[:3])))
    save('cortes.csv',trans)
    def check(name,new,cut,expect,truth,source=A):
        state,j=match(source,new,cut)
        assert state==expect,(name,state,expect)
        controls.append(dict(caso=name,resultado=state,alvo='' if j==None else j,referencia='' if truth==None else truth,
             erro_quadros='' if j==None or truth==None else j-truth))
        if j!=None and truth!=None:assert j==truth
    p=150
    check('grupos_de_5',B,p,'unico',p)
    check('volta_janela_curta',A,B.sync[4]+18,'unico',B.sync[4]+18,B)
    check('janela_deslizou',concat([probe(i) for i in bs[1:]]),p+360,'unico',p)
    check('ausente',concat([probe(i) for i in bs[1:]]),p,'sem_video',None)
    check('dois_trechos_iguais',concat([B,B]),p,'ambiguo',None)
    check('sem_quadros_anteriores',B,9,'sem_contexto',9)
    check('sem_reserva_origem',B,len(A.v)-4,'sem_contexto',None)
    check('outro_audio',B._replace(a=probe(Path('alterado.ts')).a),p,'som_divergente',None)
    check('atraso_audio_100ms',B._replace(a=[(t+9000,h) for t,h in B.a]),p,'fora_de_sincronia',None)
    check('corte_anuncio_no_ponto',B._replace(v=B.v[:p]+B.v[p+72:]),p,'sem_video',None)
    check('outra_resolucao',B._replace(rate=(('h264',1280,720,None,None),B.rate[1])),p,'formato',None)
    # Even a good match is local. A different version can diverge just after the overlap.
    check('edicao_diverge_depois',B._replace(v=B.v[:p+30]+B.v[p+102:]),p,'unico',p)
    # Remux with different transport timestamps. Check the elementary samples again.
    ff(bs[0],'-c','copy','-output_ts_offset','27','-mpegts_copyts','1','-y','remux.ts')
    check('outros_pts',probe(Path('remux.ts')),p,'unico',p)
    ff(bs[0],'-c:v','libx264','-threads','2','-preset','ultrafast','-crf','20','-c:a','copy','-y','recode.ts')
    check('mesma_cena_recodificada',probe(Path('recode.ts')),p,'sem_video',p)
    # Stress all interior frames, including GOP and .ts boundaries.
    start=time.process_time()
    sweeps=[]
    for n in range(36,len(B.v)-23):
        status,j=match(A,B,n)
        assert status=='unico' and j==n,(n,j,status)
        sweeps.append((n,j))
    elapsed=time.process_time()-start
    save('contraprovas.csv',controls)
    save('varredura.csv',[dict(inicio=sweeps[0][0],fim=sweeps[-1][0],total=len(sweeps),
         corretos=sum(i==j for i,j in sweeps),cpu_local_s=round(elapsed,4))])
    print('cortes',trans,'controles',len(controls),'varredura',len(sweeps))

avproof()
switch()
