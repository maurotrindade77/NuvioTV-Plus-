"""Independent SQLite check using the DDL from the two releases. Synthetic values only."""
from pathlib import Path
import json
import re
import sqlite3
import subprocess

here = Path(__file__).parent
src = 'app/src/main/java/com/nuvio/tv/data/local/PlaybackUsageDb.kt'
prior = subprocess.check_output(['git','show','tcl-p755-candidato-19:'+src], text=True)
current = Path(src).read_text()
ddl = current.split('override fun onUpgrade')[1].split('migrationCheck()')[0]
db = sqlite3.connect(':memory:')
db.row_factory = sqlite3.Row
cut = 1710000000000
for statement in re.findall(r'"(CREATE TABLE [^"]+)"',prior):
    db.execute(statement)
for i, scope in enumerate(('1:A:a','1:B:b','1:guest:guest')):
    db.execute('INSERT INTO coverage VALUES(?,?,?)',(scope,cut-15000,int(i==0)))
    db.execute("INSERT INTO ledger VALUES(?,?,'',?,?,?)",(scope,'2024-03-09',11000000000+i,7,int(i==1)))
    for n in range(1,11):
        db.execute("INSERT INTO history VALUES(?,?,?,'Film','Test',0,1000000000,150,2,0,1,null)",
                   (scope+str(n),scope,cut-14000+n))
db.execute("INSERT INTO active VALUES('open',1)")
db.execute("INSERT INTO ledger VALUES('1:A:a','2024-03-09','open',0,17,0)")
db.execute('PRAGMA user_version=1')
db.commit()

def snapshot():
    names = ['coverage','active','ledger','history']
    version = db.execute('PRAGMA user_version').fetchone()[0]
    data = {'schema':version}
    if version == 2:
        names += ['gaps','sequence']
    for name in names:
        data[name] = [dict(r) for r in db.execute('SELECT * FROM '+name)]
    return data

before = snapshot()
for abort in (True, False):
    db.execute('BEGIN')
    for sql in re.findall(r'db\.execSQL\("([^"]+)"',ddl):
        db.execute(sql,(cut,) if '?' in sql else ())
    if abort:
        db.rollback()
        assert snapshot() == before
    else:
        db.execute('PRAGMA user_version=2')
        db.commit()
after = snapshot()
assert after['gaps'] == [dict(owner='1:A:a', start=cut-15000, stop=cut, reason='LEGACY')]
assert all(r['gap']==0 for r in after['coverage'])
assert before['history'] == [{k:r[k] for k in before['history'][0]} for r in after['history']]
assert all(r['observed'] is None for r in after['history'])
assert after['ledger'][-1]['pending'] == 17
for data in (before,after):
    (here/('schema-%d.json' % data['schema'])).write_text(json.dumps(data,indent=2)+'\n')
print('v1 rollback OK, v2 DDL OK, titles',len(after['history']),'bytes',sum(r['media'] for r in after['ledger']))
