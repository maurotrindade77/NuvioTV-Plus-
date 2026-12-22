"""Compara os dois cortes conhecidos do controle com a janela comum de 105 s."""
from pathlib import Path
from hashlib import sha256
import json
import sys
from qualidade import rows, require

def evidence(root, leg, run, failed=False):
    name='repair-'+leg
    path=Path(root)/('tcl-'+name)/name
    rev=(path/'revision.txt').read_text().strip()
    require(rev=={'A':'5f47775ae8820f883f46441ae9de8c21ee380075','C':'d7486e5cd3379ad830fc88aaf212fc688ca6687b'}[leg],name)
    data=(path/'full/observations.txt').read_bytes()
    trace,=[t for t in data.decode().split('sportCase=') if t.startswith('hole-absent ')]
    inst=(path/'full/instrument.txt').read_text()
    require(('FAILURES!!!' if failed else 'OK (1 test)') in inst, name)
    end,=rows(trace,'sportResult')
    post,=rows(trace,'sportPost')
    require(int(post['requests'])==len(rows(trace,'sportGet')),name)
    errors=[int(t['sportFatal']) for t in rows(trace,'sportFatal')]
    require(errors and end['terminal']=='false',name)
    def next_time(key,**values):
        return next((int(t[key]) for t in rows(trace,key) if int(t[key])>errors[-1]
                     and all(t[k]==v for k,v in values.items())),None)
    joint=next_time('sportBoth')
    require((joint is None)==failed,name)
    require(int(end['elapsed']) >= (87000 if failed else 105000), name)
    if not failed:
        require(int(end['last'])>joint>errors[-1] and int(end['requests'])==int(post['requests']), name)
    return dict(run=run, control=leg, revision=rev, sha256=sha256(data).hexdigest(),
                status='failed' if failed else 'passed', fatal_ms=errors,
                first_get_after_last_ms=next_time('sportGet',fail='false'),
                frame_ms=next_time('sportFrame'), audio_clock_ms=next_time('sportClock'),
                joint_ms=joint,last_joint_ms=int(end['last']),snapshot_ms=int(end['t']),
                elapsed_ms=int(end['elapsed']),requests_at_snapshot=int(end['requests']),
                requests_after_stop=int(post['requests']))

if __name__=='__main__':
    old1, old2, current = sys.argv[1:]
    print(json.dumps([evidence(old1,'A',51104791690,True),evidence(old2,'A',51104791690,True),
                      *[evidence(current,k,51125319484) for k in 'AC']],indent=2))
