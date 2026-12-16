"""Run on a checkout with tag tcl-p755-candidato-19, no user files."""
import sqlite3, re, subprocess
def source(name):
    return subprocess.check_output(['git','show','tcl-p755-candidato-19:app/src/main/java/com/nuvio/tv/data/local/'+name+'.kt'],text=True)
db=sqlite3.connect(':memory:')
sql=source('PlaybackUsageDb')
for query in re.findall(r'"(CREATE TABLE [^"]+)"',sql):
    db.execute(query)
queries=re.findall('"""(.*?)"""',sql,re.S)
def stmt(prefix):
    return next(q for q in queries if q.startswith(prefix))
def cover(owner):
    db.execute(re.search(r'"(INSERT OR IGNORE INTO coverage[^"]+)"',sql)[1],(owner,100))
cover('A')
cover('B')
db.execute(re.search(r'"(UPDATE coverage SET gap=1)"',sql)[1])
cover('A')
cover('C')
print('coverage after pause, resume, new profile',db.execute('SELECT owner,gap FROM coverage ORDER BY owner').fetchall())
for owner in ['A','B']:
    for n in [*range(11),0]:
        key=owner+str(n)
        db.execute(stmt('INSERT OR REPLACE INTO history'),(key,owner,100 if owner=='A' else 100+n,'test','',1,1,1,1,0,1,key))
        db.execute(stmt('DELETE FROM history'),(owner,owner))
    print(owner,[row[0] for row in db.execute('SELECT id FROM history WHERE owner=? ORDER BY started DESC,position DESC',(owner,))])
