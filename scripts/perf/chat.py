"""Compare the first merchant inbox page on two isolated application images."""
import importlib.util
import json
import math
import re
import secrets
import statistics
import subprocess
import sys
import tempfile
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SEED = """
CREATE TABLE digits(d INT);
INSERT INTO digits VALUES(0),(1),(2),(3),(4),(5),(6),(7),(8),(9);
INSERT INTO user(id,nickname)
  SELECT 1+a.d+10*b.d, CONCAT('buyer-',1+a.d+10*b.d) FROM digits a CROSS JOIN digits b;
INSERT INTO chat_message(user_id,sender_type,content,is_read,created_at)
  SELECT u.id,0,CONCAT('msg-',u.id,'-',a.d+10*b.d),0,
         DATE_ADD('2026-01-01', INTERVAL (u.id+100*(a.d+10*b.d)) SECOND)
  FROM user u CROSS JOIN digits a CROSS JOIN digits b ORDER BY 5;
INSERT INTO chat_session(user_id,last_id)
  SELECT user_id,MAX(id) FROM chat_message GROUP BY user_id;
"""


def measure(image):
    spec=importlib.util.spec_from_file_location("stack",ROOT/'scripts/docker-e2e.py')
    st=importlib.util.module_from_spec(spec)
    spec.loader.exec_module(st)
    st.ENV['TEST_IMAGE']=image
    image_id=subprocess.check_output(['docker','image','inspect',image,'--format','{{.Id}}']).decode().strip()
    with tempfile.TemporaryDirectory(prefix=st.PROJECT) as tmp:
        folder=st.folder=Path(tmp)
        ddl=re.findall(r'^CREATE TABLE .*?^\) ENGINE=.*?;$',(ROOT/'database/schema.sql').read_text('utf8'),re.M|re.S)
        assert len(ddl)>=36 and all('INSERT INTO' not in t for t in ddl)
        (folder/'init.sql').write_text('SET NAMES utf8mb4;\n'+'\n'.join(ddl)+SEED,encoding='utf8')
        (folder/'compose.yaml').write_text(st.CONFIG,encoding='utf8')
        (folder/'sink.js').write_text(st.SINK,encoding='utf8')
        try:
            st.compose('up','-d','--wait','--wait-timeout','170','--pull','never')
            st.base='http://'+st.compose('port','app','8080')
            assert st.base.startswith('http://127.0.0.1:')
            key,answer=secrets.token_hex(16),secrets.token_hex(2)
            st.redis('SET','captcha:'+key,answer,'EX','60')
            staff=st.api('pub/admin/login',dict(username='admin',password=st.PASSWORD,
                        captchaKey=key,captchaCode=answer))['token']
            samples=[]
            endpoint='admin/chat/users?page=1&size=30'
            for i in range(35):
                start=time.perf_counter()
                page=st.api(endpoint,token=staff)
                elapsed=(time.perf_counter()-start)*1000
                rows=[(r['userId'],r['lastMessage'],r['unreadCount']) for r in page['list']]
                assert page['total']==100 and rows==[(j,f'msg-{j}-99',100) for j in range(100,70,-1)],rows
                if i>=5:
                    samples.append(round(elapsed,3))
            return dict(image=image,imageId=image_id,endpoint=endpoint,users=100,messages=10000,
                        warmup=5,concurrency=1,failures=0,samplesMs=samples,
                        p50Ms=statistics.median(samples),p95Ms=sorted(samples)[math.ceil(.95*len(samples))-1])
        finally:
            st.compose('down','--volumes','--timeout','12')


if __name__=='__main__':
    if not __debug__ or len(sys.argv)!=2:
        raise SystemExit('Usage: python scripts/perf/chat.py <new-result.json>')
    output=Path(sys.argv[1])
    if output.exists():
        raise FileExistsError(output)
    results=[measure('xianguoji-server:'+tag) for tag in ['before-chat-5e25507','local']]
    output.write_text(json.dumps(results,indent=2)+'\n',encoding='utf8')
    print([(r['p50Ms'],r['p95Ms']) for r in results])
