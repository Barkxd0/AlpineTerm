"""Exercise the Android schema and recovery SQL against a disk-backed database."""
import re, sqlite3, tempfile
from pathlib import Path
src=Path('src/dev/aiwolfie/alpineterm')
schema=(src/'ProjectBrain.java').read_text()
commands=re.findall(r'db.execSQL\("([^"]+)"\)',schema)
with tempfile.TemporaryDirectory() as temp:
    path=Path(temp)/'projects.db'
    db=sqlite3.connect(path)
    db.execute('pragma journal_mode=wal')
    for sql in commands:db.execute(sql)
    for group in ('one','two'):
        db.execute('insert into edges values(?,?,?,?)',(group,'app','uses','database'))
        db.execute('insert into tasks(project,title) values(?,?)',(group,'test'))
    db.execute("update tasks set done=1 where project='one'")
    for state in ('Ready','Running','Completed','Stopped'):
        db.execute('insert into jobs(project,prompt,model,state,report) values(?,?,?,?,?)',('one','test','local',state,'partial'))
    db.commit()
    db.execute("delete from jobs")
    db.close()
    db=sqlite3.connect(path)
    for sql in commands:
        if sql.startswith('UPDATE'):db.execute(sql)
    assert db.execute('select state from jobs order by id').fetchall()==[('Draft',),('Interrupted',),('Completed',),('Stopped',)]
    assert db.execute('select report from jobs where id=2').fetchone()==('partial',)
    assert db.execute("select done from tasks where project='two'").fetchone()==(0,)
    assert db.execute("select object from edges where project='one'").fetchall()==[('database',)]
    db.close()
print('Disk queue rollback, restart, partial report, planner and graph isolation passed')
