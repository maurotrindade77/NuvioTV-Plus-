"""Audita classes exercitadas, capturas de emulador e variações do relógio de animação."""
import hashlib
import json
from pathlib import Path
import struct
import sys
from xml.etree import ElementTree as ET
from qualidade import require

root=Path(sys.argv[1])
suite=root/'tcl-android-fixtures'
screens={}
def screen(file,size):
    data=file.read_bytes()
    require(data.startswith(b'\x89PNG\r\n\x1a\n') and data[-8:-4]==b'IEND',file)
    width,height=struct.unpack('>II',data[16:24])
    require((width,height)==({1080:(1920,1080),720:(1280,720)}[size]),file)
    screens[file.name]=hashlib.sha256(data).hexdigest()

for edition in 'AC':
    name='repair-'+edition+'-long'
    folder=root/('tcl-'+name)/name
    if edition=='A':
        # The C32 control finished playback, then hit a C31-only assertion on the first screenshot.
        require((folder/'revision.txt').read_text().strip()=='0299408e7e7e77baa2390956d175f7f72b5b45c4', 'C32 control')
        require("TestTag = 'manual-card-69'" in (folder/'header-1080-1.0-A.txt').read_text(), 'original failure')
        require('OK (1 test)' in (folder/'full/instrument.txt').read_text(), 'original timed trial')
        rerun=root/'tcl-header-A'
        require((rerun/'tree.txt').read_text().strip()=='ff311922d0f3896ed4d5de35cae549086a95601a', 'test revision')
        require((rerun/'control-tree.txt').read_bytes()==(folder.parent/'control-tree.txt').read_bytes(), 'control tree')
        folder=rerun/'header-A'
        require((folder/'revision.txt').read_text().strip()=='0299408e7e7e77baa2390956d175f7f72b5b45c4', 'control revision')
        require("versionCode=1117 " in (folder/'installation.txt').read_text(), 'C32 installed')
    for size in [1080,720]:
        for scale in ['1.0','1.25']:
            trial=f'header-{size}-{scale}-{edition}'
            require('OK (1 test)' in (folder/(trial+'.txt')).read_text(),trial)
            for status in ['search','ready']:
                screen(folder/(trial+'-'+status+'.png'),size)
            require(screens[trial+'-search.png']!=screens[trial+'-ready.png'],trial)
    if edition=='C':
        for scale in ['0','0.5','1']:
            require('OK (1 test)' in (folder/('timer-'+scale+'.txt')).read_text(),scale)

cases=[]
for report in (suite/'suite').glob('TEST-*.xml'):
    for item in ET.parse(report).iter('testcase'):
        name=item.get('classname').split('.')[-1]
        if name in ['C32RemoteTest','C32PlaybackRouteTest','C23SourceCardTest'] or item.get('name')=='c21Remote':
            require(len(item)==0,name)
            cases.append(name+'.'+item.get('name'))
require(len(set(cases))==len(cases)==11,'missing remote control tests')
for tag in ['intro','countdown','target','end','INITIAL','CURRENT','EPISODE']:
    screen(suite/('c32-'+tag+'.png'),1080)
require(len(screens)==23,'screens')
print(json.dumps(dict(tests=sorted(cases),header_rerun=51181519107,original_failure="C32 control expected index 69",header_controls=8,timers=['0','0.5','1'],screens=screens),indent=2))
