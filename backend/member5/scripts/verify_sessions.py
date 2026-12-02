"""Actual Shiro HTTP checks with in-memory cookies and redacted evidence.
Uses dev H2, no real ES/Rabbit/MySQL. Stops only its own JAR process.
"""
import argparse
from datetime import datetime,timezone,timedelta
from http.cookiejar import CookieJar
import json,os,socket,subprocess,time
from pathlib import Path
from urllib.request import Request,build_opener,HTTPCookieProcessor,HTTPRedirectHandler
from urllib.error import HTTPError,URLError
from urllib.parse import urlencode

ROOT=Path(__file__).resolve().parents[1]
class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self,*args):return None

def main():
    p=argparse.ArgumentParser();p.add_argument('--java',default='java');p.add_argument('--port',type=int,default=18385)
    p.add_argument('--mgmt-port',type=int,default=18386);p.add_argument('--evidence-dir',default=str(ROOT/'evidence'))
    args=p.parse_args();out=Path(args.evidence_dir);out.mkdir(exist_ok=True,parents=True)
    for port in [args.port,args.mgmt_port]:
        with socket.socket() as s:assert s.connect_ex(('127.0.0.1',port))!=0,'Use unused ports'
    base=f'http://127.0.0.1:{args.port}';cookies=CookieJar();client=build_opener(HTTPCookieProcessor(cookies),NoRedirect())
    checks=[];secrets=['CinemaDemo123!','WrongPassword123!']
    def call(method,path,body=None,expected=200,form=False):
        data=None if body is None else (urlencode(body).encode() if form else json.dumps(body).encode())
        req=Request(base+path,data=data,method=method,headers={'Content-Type':'application/x-www-form-urlencoded' if form else 'application/json','X-Trace-Id':'member5-session-verify'})
        try:r=client.open(req,timeout=8)
        except HTTPError as ex:r=ex
        with r:
            raw=r.read();assert r.status==expected,f'{path}: {r.status}, expected {expected}'
            assert r.headers.get('X-Trace-Id')=='member5-session-verify'
            for c in cookies:
                if c.value not in secrets:secrets.append(c.value)
            checks.append({'method':method,'path':path,'expected':expected,'actual':r.status,'result':'PASS'})
            return json.loads(raw) if raw else {}
    log=out/'session-verification-runtime.log'
    with log.open('w',encoding='utf-8') as stream:
        child=subprocess.Popen([args.java,'-Dfile.encoding=UTF-8','-jar',str(ROOT/'checkin-service/target/checkin-service-1.0.0.jar'),
            '--spring.profiles.active=dev',f'--server.port={args.port}',f'--management.server.port={args.mgmt_port}'],cwd=ROOT,
            stdout=stream,stderr=subprocess.STDOUT,creationflags=subprocess.CREATE_NO_WINDOW if os.name=='nt' else 0)
        try:
            deadline=time.monotonic()+70
            import urllib.request
            while True:
                assert child.poll() is None,'Application exited; inspect local log'
                try:
                    with urllib.request.urlopen(f'http://127.0.0.1:{args.mgmt_port}/actuator/health',timeout=2) as r:
                        assert r.status==200;break
                except (URLError,TimeoutError):
                    if time.monotonic()>deadline:raise TimeoutError('Startup timeout')
                    time.sleep(.3)
            call('GET','/ticket-admin/api/search',expected=302)
            call('POST','/ticket-admin/api/login',{'username':'checker01','password':'WrongPassword123!'},expected=401,form=True)
            call('POST','/ticket-admin/api/login',{'username':'checker01'},expected=400,form=True)
            result=call('POST','/ticket-admin/api/login',{'username':'checker01','password':'CinemaDemo123!'},form=True)
            assert result['authenticated'] and 'CHECKER' in result['roles']
            assert any(c.name=='JSESSIONID' and c.path=='/' for c in cookies)
            call('GET','/ticket-admin/api/search')
            call('POST','/ticket-admin/api/login',{'username':'checker01','password':'WrongPassword123!'},expected=401,form=True)
            call('GET','/ticket-admin/api/search',expected=302)
            call('POST','/ticket-admin/api/login',{'username':'checker01','password':'CinemaDemo123!'},form=True)
            first=call('POST','/ticket-admin/api/checkin',{'ticketCode':'TKT-DEMO-0001','showtimeId':9})
            assert first['status']=='SUCCESS'
            repeat=call('POST','/ticket-admin/api/checkin',{'ticketCode':'TKT-DEMO-0001','showtimeId':9})
            assert repeat['status']=='ALREADY_CHECKED_IN'
            call('POST','/ticket-admin/api/logout',{})
            call('GET','/ticket-admin/api/search',expected=302)
        finally:
            child.terminate()
            try:child.wait(timeout=10)
            except subprocess.TimeoutExpired:child.kill();child.wait(timeout=5)
    content=log.read_text(encoding='utf-8');assert all(secret not in content for secret in secrets),'Sensitive data in runtime log'
    result={'timestamp':datetime.now(timezone(timedelta(hours=8))).isoformat(),'result':'PASS','checks':checks,
        'sensitiveLogCheck':'PASS','scope':'Actual packaged JAR/Shiro/session cookie/transactional H2 checkin; ES unavailable fallback; no real MySQL/ES/Rabbit or browser/proxy verification'}
    (out/'session-verification.json').write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf-8')
    print('PASS:',len(checks),'actual session HTTP checks; no passwords or full cookie values in evidence')
if __name__=='__main__':main()
