"""Extrai o trecho de cada busca na mídia sintética com o log do aplicativo."""
from pathlib import Path
import re, sys, csv
from xml.etree import ElementTree as ET
root=Path(sys.argv[1])
def inspect(folder, edition, kind):
    xml, = folder.glob('TEST-*.xml')
    cases=ET.parse(xml).findall('.//testcase')
    assert all(not any(t.tag in ('failure','error','skipped') for t in c) for c in cases)
    methods={c.get('name') for c in cases if c.get('classname').endswith('.C44VodSeekAndroidTest')}
    assert methods == {'directRangeAndResume','transient502AndResume'} | ({'persistent502PauseRebuildAndResume'} if kind=='suite' else set())
    current=None
    finished=[]
    for line in (folder/'observations.txt').read_text().splitlines():
        if 'C44Vod' not in line:continue
        fields=dict(re.findall(r'(\w+)=([^\s]+)',line))
        if 'origin' in fields:
            assert current is None
            current=dict(version=edition,execution=kind,scenario='persistent' if fields['persistent']=='true' else 'transient' if fields['fault']=='true' else 'direct',
                         origin=int(fields['origin']),target=int(fields['target']),firstScheduledVideoUs=None,errors=0,
                         pendingMs=None,rebuilt=None,video=None,audio=None,playMs=None,positionMs=None,http502=None,saved=None,reopened=None)
        if current is None:continue
        if 'firstScheduledVideoUs' in fields:current['firstScheduledVideoUs']=int(fields['firstScheduledVideoUs'])
        if 'onPlayerError' in fields:current['errors']+=1
        if 'ENTRY attempts=' in line:current['pendingMs']=int(fields['target'])
        if 'rebuilt' in fields:current.update(rebuilt=fields['rebuilt'],video=int(fields['video']),audio=int(fields['audio']))
        if 'play' in fields:current.update(playMs=int(fields['ms']),positionMs=int(fields['play']),http502=int(fields['502']))
        if 'saved' in fields:current['saved']=int(fields['saved'])
        if 'reopenedMs' in fields:
            current['reopened']=int(fields['reopenedMs'])
            assert current['target']==142138
            assert 140000<=current['saved']<=151000 and 135000<=current['reopened']<=160000
            if current['scenario']=='persistent':
                assert current['errors']>=2 and current['http502']>=2 and current['rebuilt']=='true'
                assert 139000<=current['pendingMs']<=145000 and current['video']>0 and current['audio']>0
            else:
                assert current['http502']==int(current['scenario']=='transient') and 140000000<=current['firstScheduledVideoUs']<=144000000
            finished.append(current)
            current=None
    assert len(finished)==len(methods)
    return finished

data=[]
for mode,version in [('A','C43'),('C','C44')]:
    data+=inspect(root/'tcl-range'/('seek-c44-'+mode),version,'range')
data+=inspect(root/'tcl-android-fixtures'/'suite','C44','suite')
out=csv.DictWriter(sys.stdout,fieldnames=data[0].keys(),lineterminator='\n')
out.writeheader()
out.writerows(data)
