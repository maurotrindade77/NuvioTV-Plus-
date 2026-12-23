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
    sha,code = ('924862259cbc9067171d8e2bfb4757ed54a09331',1118) if edition=='A' else ('32223f1a7953a63cfab6dc95e96215c6529a0a36',1119)
    require((folder/'revision.txt').read_text().strip()==sha, 'wrong revision')
    require('OK (1 test)' in (folder/'full/instrument.txt').read_text(), 'timed trial')
    require(f"code={code} " in (folder/'full/installation.txt').read_text(), 'wrong installation')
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
print(json.dumps(dict(tests=sorted(cases),header_controls=8,timers=['0','0.5','1'],screens=screens),indent=2))
