"""Real auth-service + real integrated member3 JAR over HTTP; no JWT mocks.
Requires member3 working-copy optional build. Uses isolated H2, disables Nacos.
"""
import argparse
from datetime import datetime, timezone, timedelta
import json
import os
from pathlib import Path
import secrets
import socket
import subprocess
import time
import urllib.error
import urllib.request

ROOT=Path(__file__).resolve().parents[1]

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--java',default='java')
    parser.add_argument('--schedule-jar',required=True)
    parser.add_argument('--auth-port',type=int,default=18181)
    parser.add_argument('--schedule-port',type=int,default=18182)
    args=parser.parse_args()
    for port in [args.auth_port,args.schedule_port]:
        with socket.socket() as s:assert s.connect_ex(('127.0.0.1',port))!=0,'Choose unused ports'
    evidence=ROOT/'evidence';evidence.mkdir(exist_ok=True)
    secret=secrets.token_urlsafe(48)
    service={x:secrets.token_urlsafe(32) for x in ['ORDER','CHECKIN','COORDINATOR']}
    hidden=[secret,*service.values(),'CinemaDemo123!']
    checks=[];children=[];logs=[]
    def request(port,method,path,body=None,token=None,expected=200,extra=None):
        headers={'Content-Type':'application/json','X-Trace-Id':'member2-member3-real-http'}
        if token:headers['Authorization']='Bearer '+token
        if extra:headers.update(extra)
        req=urllib.request.Request(f'http://127.0.0.1:{port}'+path,headers=headers,method=method,
            data=None if body is None else json.dumps(body).encode())
        try:r=urllib.request.urlopen(req,timeout=5)
        except urllib.error.HTTPError as ex:r=ex
        with r:
            data=r.read();status=r.status
            assert status==expected,f'{method} {path}: {status}, expected {expected}'
            assert r.headers.get('X-Trace-Id')=='member2-member3-real-http'
            checks.append({'service':'auth' if port==args.auth_port else 'schedule','method':method,'path':path,'status':status,'result':'PASS'})
            return json.loads(data) if data else {},r.headers
    def start(label,jar,port,env):
        stream=(evidence/f'member3-http-{label}.log').open('w',encoding='utf-8');logs.append(stream)
        child=subprocess.Popen([args.java,'-Dfile.encoding=UTF-8','-jar',str(Path(jar).resolve()),f'--server.port={port}'],cwd=ROOT,env=env,
            stdout=stream,stderr=subprocess.STDOUT,creationflags=subprocess.CREATE_NO_WINDOW if os.name=='nt' else 0)
        children.append(child);deadline=time.monotonic()+70
        while True:
            assert child.poll() is None,'Process exited: '+label
            try:request(port,'GET','/actuator/health');break
            except (urllib.error.URLError,TimeoutError):
                if time.monotonic()>deadline:raise TimeoutError('Startup timeout: '+label)
                time.sleep(.3)
    try:
        authenv=os.environ.copy()|{'SPRING_PROFILES_ACTIVE':'dev','CINEMA_SECURITY_JWT_SECRET':secret,
            'CINEMA_SECURITY_ISSUER':'cinema-cross-test','CHECKER_BOOTSTRAP_ENABLED':'false'}
        start('auth',ROOT/'auth-service/target/auth-service-1.2.0.jar',args.auth_port,authenv)
        tokens={}
        for username in ['viewer','admin']:
            data,_=request(args.auth_port,'POST','/api/auth/login',{'username':username,'password':'CinemaDemo123!'})
            tokens[username]=data['accessToken'];hidden.append(data['accessToken'])
        env=os.environ.copy()|{'SPRING_PROFILES_ACTIVE':'member2-compat','JWT_SECRET':secret,'JWT_ISSUER':'cinema-cross-test',
            'SPRING_DATASOURCE_URL':'jdbc:h2:mem:schedule_cross;MODE=MySQL;DB_CLOSE_DELAY=-1',
            'SPRING_DATASOURCE_USERNAME':'sa','SPRING_DATASOURCE_PASSWORD':'','SPRING_DATASOURCE_DRIVER_CLASS_NAME':'org.h2.Driver',
            'SPRING_SQL_INIT_MODE':'always','SPRING_SQL_INIT_SCHEMA_LOCATIONS':'classpath:schema-h2.sql',
            'SPRING_SQL_INIT_ENCODING':'UTF-8','SPRING_CLOUD_NACOS_DISCOVERY_ENABLED':'false',
            'CINEMA_ADMIN_DEVELOPMENT_ENABLED':'false','SCHEDULE_SERVICE_BEARER_TOKEN':'',
            'SCHEDULE_ALLOW_LEGACY_WITH_SCOPED':'false','CORS_ALLOWED_ORIGINS':'http://localhost:5173',
            **{'SCHEDULE_'+key+'_BEARER_TOKEN':value for key,value in service.items()}}
        start('schedule',args.schedule_jar,args.schedule_port,env)
        for path in ['/api/movies','/api/cinemas','/api/halls','/api/halls/1/seats']:
            request(args.schedule_port,'GET',path)
        request(args.schedule_port,'GET','/api/showtimes/999999',expected=404)
        request(args.schedule_port,'GET','/api/admin/movies',expected=401)
        request(args.schedule_port,'GET','/api/admin/movies',token=tokens['viewer'],expected=403)
        request(args.schedule_port,'GET','/api/admin/movies',token=tokens['admin'])
        _,headers=request(args.schedule_port,'OPTIONS','/api/admin/showtimes/1',extra={
            'Origin':'http://localhost:5173','Access-Control-Request-Method':'PUT',
            'Access-Control-Request-Headers':'X-Operation-Id,If-Match'})
        assert 'X-Operation-Id' in headers['Access-Control-Expose-Headers']
        for token in tokens.values():request(args.schedule_port,'GET','/internal/showtimes/1',token=token,expected=401)
        request(args.schedule_port,'GET','/internal/cancellations/pending',token=service['COORDINATOR'])
        request(args.schedule_port,'GET','/internal/halls/1/seats',token=service['ORDER'])
        request(args.schedule_port,'GET','/internal/halls/1/seats',token=service['CHECKIN'],expected=403)
        request(args.schedule_port,'GET','/internal/showtimes/999999',token=service['CHECKIN'],expected=404)
        request(args.schedule_port,'GET','/internal/showtimes/1',token=service['COORDINATOR'],expected=403)
        request(args.schedule_port,'GET','/internal/cancellations/pending',token='forged',expected=401)
        request(args.schedule_port,'GET','/api/admin/movies',token=service['COORDINATOR'],expected=401)
    finally:
        for child in reversed(children):
            child.terminate()
            try:child.wait(timeout=10)
            except subprocess.TimeoutExpired:child.kill();child.wait(timeout=5)
        for stream in logs:stream.close()
    for label in ['auth','schedule']:
        content=(evidence/f'member3-http-{label}.log').read_text(encoding='utf-8')
        assert all(x not in content for x in hidden),'Secret leaked in '+label
    result={'timestamp':datetime.now(timezone(timedelta(hours=8))).isoformat(),'result':'PASS','checks':checks,
        'setup':'Actual auth-service1.2.0 Boot3.3.5 and actual member3 schedule Boot3.2.9 with reviewed overlay; TCP HTTP; H2; Nacos disabled',
        'sensitiveLogCheck':'PASS','limits':'No MySQL/Nacos/Sentinel-console/ZooKeeper/real order or Shiro/ES/MQ integration verified here'}
    (evidence/'member3-http-smoke.json').write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf-8')
    print(f'PASS: {len(checks)} actual cross-service HTTP checks; auth-issued JWT verified by original Boot3.2.9 schedule')

if __name__=='__main__':main()
