"""Measure chat visibility and read side effects in a disposable Docker environment."""
import json
import re
import runpy
import secrets
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]


def measure(env):
    api, sql, redis = (env[k] for k in ('api', 'sql', 'redis'))
    phone = '13800000001'
    api('pub/auth/sms/send', {'phone': phone})
    user = api('pub/auth/login/sms', {'phone': phone, 'code': '1234'})['token']
    key, answer = secrets.token_hex(16), secrets.token_hex(2)
    redis('SET', 'captcha:' + key, answer, 'EX', '60')
    staff = api('pub/admin/login', {
        'username': 'admin', 'password': env['PASSWORD'], 'captchaKey': key, 'captchaCode': answer
    })['token']
    uid = int(sql('SELECT MIN(id) FROM user'))
    values = ','.join(
        f"({uid},0,'msg{i}',NOW() - INTERVAL {201-i} SECOND,1)" for i in range(1, 201)
    )
    sql('INSERT INTO chat_message(user_id,sender_type,content,created_at,is_read) VALUES ' + values)

    def check(path, token, sender, latest):
        def unread():
            return int(sql(f'SELECT COUNT(*) FROM chat_message WHERE user_id={uid} '
                           f'AND sender_type={sender} AND is_read=0'))

        before = unread()
        page = api(path, token=token)
        ids = [row['id'] for row in page['list']]
        return dict(path=path.split('&userId=')[0], total=page['total'], returned=len(ids),
                    firstId=ids[0], lastId=ids[-1], latestId=latest, latestVisible=latest in ids,
                    unreadBefore=before, unreadAfter=unread())

    reply = api(f'admin/chat/reply?userId={uid}', {'msgType': 'text', 'content': 'staff-reply-201'}, staff)
    buyer_view = check('u/chat/messages?page=1&size=100', user, 1, reply['id'])
    incoming = api('u/chat/send', {'msgType': 'text', 'content': 'buyer-question-202'}, user)
    staff_view = check(f'admin/chat/messages?page=1&size=200&userId={uid}', staff, 0, incoming['id'])
    return [buyer_view, staff_view]


def main():
    # Reuse the project's isolated Compose configuration and helper functions.
    compose = runpy.run_path(str(ROOT / 'scripts/docker-e2e.py'))['compose']
    env = compose.__globals__
    with tempfile.TemporaryDirectory(prefix=env['PROJECT']) as tmp:
        folder = env['folder'] = Path(tmp)
        schema = (ROOT / 'database/schema.sql').read_text('utf8')
        tables = re.findall(r'^CREATE TABLE .*?^\) ENGINE=.*?;$', schema, re.M | re.S)
        if len(tables) < 36 or any('INSERT INTO' in t for t in tables):
            raise RuntimeError('Check schema extraction before running')
        init = 'SET NAMES utf8mb4;\n' + '\n'.join(tables) + env['SEED']
        (folder / 'init.sql').write_text(init, encoding='utf8')
        (folder / 'compose.yaml').write_text(env['CONFIG'], encoding='utf8')
        (folder / 'sink.js').write_text(env['SINK'], encoding='utf8')
        try:
            compose('up', '-d', '--wait', '--wait-timeout', '170', '--pull', 'never')
            env['base'] = 'http://' + compose('port', 'app', '8080')
            if not env['base'].startswith('http://127.0.0.1:'):
                raise RuntimeError('Expected an isolated local endpoint')
            print(json.dumps(measure(env), indent=2))
        finally:
            compose('down', '--volumes', '--timeout', '12')


if __name__ == '__main__':
    main()
