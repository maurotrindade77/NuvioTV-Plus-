"""Compara apenas os 18 controles comuns das duas execuções em emuladores distintos."""
from pathlib import Path
import json
import runpy
import sys
from qualidade import require, review
from recuperacao import assessment

if __name__=='__main__':
    before, after=map(Path,sys.argv[1:])
    compare=runpy.run_path(Path(__file__).with_name('conferir-tv.py'))['series']
    output={}
    media=None
    for lab,edition,code in [('A','C31',1116),('C','C32',1117)]:
        name='repair-'+lab
        revisions=['058b8225411846a70bb2a19534a6e4d5fe7a371f','ae70132371954fcd9c708e61213bd2d562aef512']
        snapshots=[]
        for root, rev in zip([before,after],revisions):
            folder=root/('tcl-'+name)/name
            ledger,summary=compare(root,name,rev if lab=='C' else '5f47775ae8820f883f46441ae9de8c21ee380075',code)
            if media is None: media=ledger
            require(ledger==media,'timeline')
            data=(folder/'full/observations.txt').read_text().split('sportCase=')[1:]
            for chunk in data:
                review(chunk)
                key=chunk.split()[0]+':'+chunk.split()[1].split('=')[1]
                if key in ('persistent:production','hole-absent:production','hole-fourth:production','hole-return:production'):
                    summary[key].update(assessment(chunk))
            snapshots.append(summary)
        require(list(snapshots[0])==list(snapshots[1]),'cases')
        output[edition]=[dict(case=k,run_51067169788=snapshots[0][k],run_51074646954=snapshots[1][k])
                         for k in snapshots[0]]
    print(json.dumps(output,indent=2))
