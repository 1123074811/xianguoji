from pathlib import Path
import os, runpy, sys
root=Path(__file__).resolve().parents[3]
path=root/'scripts/docker-e2e.py'
os.environ.update(EVIDENCE_RUN='home-06/'+sys.argv[1],TEST_EVIDENCE='0',TEST_IMAGE='xianguoji-server:buyer-test',TEST_BROWSER='1')
os.environ.pop('TEST_INTENT',None)
os.environ.pop('TEST_CHAT',None)
out=Path(__file__).parent/sys.argv[1]
out.mkdir(exist_ok=False)
# Reuse the repository's disposable Compose fixture, synthetic login, mock payment and coupon assertions.
# Execute only the standard scenario through test login, then run the audit in that same stack.
source=path.read_text('utf8')
start=source.index("    staff = staff_login['token']")+len("    staff = staff_login['token']")
stop=source.index("if __name__ == '__main__':")
source=source[:start]+"\n    audit(globals(),user,staff_login,None,out)\n\n"+source[stop:]
def audit(env,user,staff_login,no,out):
    runpy.run_path(str(Path(__file__).with_name('check.py')),init_globals=dict(env,user=user,staff_login=staff_login,no=no,out=out))
exec(compile(source,str(path),'exec'),{'__file__':str(path),'__name__':'__main__','audit':audit,'out':out})
