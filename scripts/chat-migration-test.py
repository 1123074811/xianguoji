"""Exercise the incremental upgrade on synthetic MySQL data, without using the review database."""
from pathlib import Path
import re
import secrets
import subprocess
import time

root = Path(__file__).resolve().parents[1]
name = "xgj-chat-upgrade-" + secrets.token_hex(5)
password = secrets.token_hex(16)
old = subprocess.check_output(['git','show','5e25507:database/schema.sql'],cwd=root).decode('utf8')
new = (root/'database/schema.sql').read_text('utf8')
migration = (root/'database/migrations/V20261016__chat_support.sql').read_bytes()
create = re.compile(r'^CREATE TABLE .*?^\) ENGINE=.*?;$',re.M|re.S)
tables = [q for q in create.findall(old) if q.startswith(('CREATE TABLE `chat_message`','CREATE TABLE `message`'))]
assert len(tables)==2 and all('INSERT INTO' not in t for t in tables)


def mysql(statement):
    return subprocess.check_output(['docker','exec','-i',name,'sh','-c',
        'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --default-character-set=utf8mb4 -N -uroot upgrade_test'],
        input=statement if isinstance(statement,bytes) else statement.encode()).decode().strip()


def digest():
    return mysql("""SELECT COUNT(*),SUM(is_read),SUM(id),SUM(CRC32(CONCAT(user_id,sender_type,content,created_at)))
                    FROM chat_message; SELECT COUNT(*),SUM(is_read),SUM(id) FROM message;""")


subprocess.run(['docker','run','-d','--rm','--pull','never','--network','none','--name',name,
                '-e','MYSQL_DATABASE=upgrade_test','-e','MYSQL_ROOT_PASSWORD='+password,'mysql:9.1'],
               check=True,stdout=subprocess.DEVNULL)
try:
    for attempt in range(90):
        if not subprocess.call(['docker','exec',name,'sh','-c',
                'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --protocol=TCP -h127.0.0.1 -uroot upgrade_test -e "SELECT 1"'],
                stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL):
            break
        time.sleep(1)
    else:
        raise RuntimeError('MySQL startup failed')
    mysql('\n'.join(tables)+"""
        INSERT INTO chat_message(user_id,sender_type,content,is_read) VALUES
        (1,0,'history',1),(1,1,'answer',0),(2,0,'still waiting',0);
        INSERT INTO message(user_id,type,title,content) VALUES(1,6,'reply','answer');""")
    before=digest()
    mysql(migration)
    upgrade=(root/'database/migrations/V20261017__chat_intent.sql').read_text('utf8')
    mysql(upgrade)
    assert all(q in new for q in create.findall(upgrade))
    assert mysql('SELECT COUNT(*) FROM chat_rollout')=='0'
    print('PASS intent migration, identical fresh table definitions and default rules')
    assert digest()==before
    rows=mysql('SELECT user_id,state,last_id FROM chat_session ORDER BY user_id;')
    assert rows=='1\tCLOSED\t12\n2\tQUEUED\t13', rows
    print('PASS migration preserves history and read flags, backfills closed and queued sessions')
    # Exercise fresh schema plus the original positional seed data, including the added columns.
    selected=['chat_inference','chat_rollout','chat_message','chat_session','chat_attachment','chat_event','support_faq','message']
    schema='\n'.join(q for q in create.findall(new) if q.split('`')[1] in selected)
    mysql('DROP TABLE '+','.join(selected)+';\n'+schema)
    for table in ['message','chat_message']:
        seed=next(line for line in new.splitlines() if line.startswith('INSERT INTO `'+table+'`'))
        mysql(seed)
    mysql(migration[migration.index(b'INSERT INTO chat_session'):])
    assert mysql('SELECT COUNT(*) FROM chat_message')=='10'
    assert mysql('SELECT COUNT(*) FROM chat_session')==mysql('SELECT COUNT(DISTINCT user_id) FROM chat_message')
    print('PASS fresh chat schema, original seed messages and session rebuild')
finally:
    subprocess.run(['docker','stop','-t','10',name],check=True,stdout=subprocess.DEVNULL)
