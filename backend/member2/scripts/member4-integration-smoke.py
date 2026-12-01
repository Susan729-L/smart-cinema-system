"""Run actual auth + peer order JARs, verify JWT/ownership/scopes, and opt into 3 JUnit E2E cases.
Peer order must be built with -Pmember2. H2/local schedule/in-memory seat locks/MQ disabled.
No peer sources are modified. No secret is written to result JSON or CLI arguments.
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
import urllib.request
import urllib.error
import xml.etree.ElementTree as ET

ROOT=Path(__file__).resolve().parents[1]

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--java',default='java')
    parser.add_argument('--order-jar',required=True)
    parser.add_argument('--maven',default='mvn')
    parser.add_argument('--settings')
    parser.add_argument('--maven-repo')
    parser.add_argument('--evidence-dir',default=str(ROOT/'evidence'))
    parser.add_argument('--auth-port',type=int,default=18281)
    parser.add_argument('--order-port',type=int,default=18284)
    args=parser.parse_args()
    out=Path(args.evidence_dir);out.mkdir(parents=True,exist_ok=True)
    for port in [args.auth_port,args.order_port]:
        with socket.socket() as sock:assert sock.connect_ex(('127.0.0.1',port))!=0,'Choose unused ports'
    jwt=secrets.token_urlsafe(48);action=secrets.token_urlsafe(32);reconcile=secrets.token_urlsafe(32)
    hidden=[jwt,action,reconcile,'CinemaDemo123!'];tokens={};children=[];streams=[];checks=[];findings=[]
    auth=f'http://127.0.0.1:{args.auth_port}';order=f'http://127.0.0.1:{args.order_port}'
    def request(base,method,path,body=None,token=None,expected=200,extra=None):
        headers={'Content-Type':'application/json','X-Trace-Id':'member2-order-peer-http'}
        if token:headers['Authorization']='Bearer '+token
        if extra:headers.update(extra)
        req=urllib.request.Request(base+path,method=method,headers=headers,
            data=None if body is None else json.dumps(body).encode())
        try:r=urllib.request.urlopen(req,timeout=10)
        except urllib.error.HTTPError as ex:r=ex
        with r:
            data=r.read();assert r.status in ([expected] if isinstance(expected,int) else expected),f'{method} {path}: {r.status} != {expected}'
            assert r.headers.get('X-Trace-Id')=='member2-order-peer-http'
            checks.append({'service':'auth' if base==auth else 'order','method':method,'path':path,'status':r.status,'result':'PASS'})
            return json.loads(data) if data else {}
    def start(label,jar,env,base):
        stream=(out/f'member4-{label}.log').open('w',encoding='utf-8');streams.append(stream)
        child=subprocess.Popen([args.java,'-Dfile.encoding=UTF-8','-jar',str(Path(jar).resolve())],
            cwd=ROOT,env=env,stdout=stream,stderr=subprocess.STDOUT,
            creationflags=subprocess.CREATE_NO_WINDOW if os.name=='nt' else 0)
        children.append(child);deadline=time.monotonic()+70
        while True:
            assert child.poll() is None,'Process exited: '+label
            try:request(base,'GET','/actuator/health');break
            except (urllib.error.URLError,TimeoutError):
                if time.monotonic()>deadline:raise TimeoutError('Startup timeout: '+label)
                time.sleep(.25)
    try:
        base_env=os.environ.copy()|{'JWT_SECRET':jwt,'JWT_ISSUER':'member2-order-integration','JWT_AUDIENCE':'cinema-main-api'}
        start('auth',ROOT/'auth-service/target/auth-service-1.2.0.jar',base_env|{
            'SPRING_PROFILES_ACTIVE':'dev','SERVER_PORT':str(args.auth_port),
            'CINEMA_SECURITY_JWT_SECRET':jwt,'CINEMA_SECURITY_ISSUER':'member2-order-integration',
            'CHECKER_BOOTSTRAP_ENABLED':'false'},auth)
        for username in ['viewer','otheruser','admin','checker01']:
            data=request(auth,'POST','/api/auth/login',{'username':username,'password':'CinemaDemo123!'})
            tokens[username]=data['accessToken'];hidden.append(data['accessToken'])
        start('order',args.order_jar,base_env|{'SPRING_PROFILES_ACTIVE':'local,member2',
            'SERVER_PORT':str(args.order_port),'MQ_ENABLED':'false','MANAGEMENT_HEALTH_RABBIT_ENABLED':'false',
            'ORDER_TIMEOUT':'PT15M','DEV_ALLOW_ANONYMOUS_INTERNAL':'false',
            'CINEMA_INTERNAL_DEV_ALLOW_ANONYMOUS_INTERNAL':'false',
            'ORDER_SERVICE_BEARER_TOKEN':action,'ORDER_RECONCILE_BEARER_TOKEN':reconcile},order)
        # A distinct seat from JUnit's 101/102/103, fresh H2 per run.
        payload={'showtimeId':1,'seatId':104}
        for username in [None,'admin','checker01']:
            request(order,'POST','/api/orders',payload,token=tokens.get(username),
                expected=401 if username is None else 403,extra={'Idempotency-Key':secrets.token_hex(16)})
        request(order,'POST','/api/orders',payload,token=tokens['viewer'],expected=[400,500])
        if checks[-1]['status'] != 400:
            checks[-1]['result']='KNOWN_PEER_CONTRACT_MISMATCH'
            checks[-1]['expected']=400
            findings.append({'owner':'member4','case':'missing Idempotency-Key','expected':400,'actual':500,
                'reason':'MissingRequestHeaderException falls into generic 500 exception handler; no peer code changed'})
        key=secrets.token_hex(16)
        created=request(order,'POST','/api/orders',payload,token=tokens['viewer'],expected=201,extra={
            'Idempotency-Key':key,'X-Debug-User-Id':'999','X-Debug-User-Role':'ADMIN'})
        identity=request(auth,'GET','/api/auth/me',token=tokens['viewer'])
        assert created['userId']==identity['id'],'Order trusted a debug header instead of JWT subject'
        number=created['orderNo']
        request(order,'GET','/api/orders/'+number,token=tokens['admin'])
        request(order,'GET','/api/orders/'+number,token=tokens['otheruser'],expected=[403,404])
        request(order,'POST','/api/orders/'+number+'/simulate-payment',{},token=tokens['admin'],expected=403)
        request(order,'POST','/api/orders',{'showtimeId':1,'seatId':105},token=tokens['viewer'],
            expected=409,extra={'Idempotency-Key':key})
        request(order,'POST','/api/orders/'+number+'/cancel',{},token=tokens['otheruser'],expected=403)
        request(order,'POST','/api/orders/'+number+'/cancel',{},token=tokens['viewer'])
        for credential in [None,tokens['admin'],tokens['viewer'],'forged',action]:
            request(order,'POST','/internal/orders/reconcile',{'batchSize':10,'requestId':'wrong-scope-test'},
                token=credential,expected=401)
        request(order,'POST','/internal/orders/reconcile',{'batchSize':10,'requestId':'member2-reconcile-pass'},token=reconcile)
        request(order,'GET','/internal/orders/operations/unknown-operation-123',token=action,expected=404)
        request(order,'GET','/internal/orders/operations/unknown-operation-123',token=reconcile,expected=401)
        request(order,'GET','/api/orders/'+number,token=action,expected=401)
        request(order,'GET','/api/showtimes/1/seats')
        test_env=base_env|{'CINEMA_E2E_BASE_URL':order,'CINEMA_E2E_AUTH_BASE_URL':auth,
            'CINEMA_E2E_USERNAME':'viewer','CINEMA_E2E_PASSWORD':'CinemaDemo123!',
            'CINEMA_E2E_OTHER_USERNAME':'otheruser','CINEMA_E2E_OTHER_PASSWORD':'CinemaDemo123!',
            'CINEMA_E2E_SHOWTIME_ID':'1','CINEMA_E2E_SEAT_IDS':'101,102,103'}
        command=[args.maven]
        if args.settings:command+=['-s',args.settings]
        if args.maven_repo:command+=['-Dmaven.repo.local='+args.maven_repo]
        command+=['-f',str(ROOT/'pom.xml'),'-B','-Dtest=ExternalBusinessTest','-Dsurefire.failIfNoSpecifiedTests=false','test']
        with (out/'member4-external-junit.log').open('w',encoding='utf-8') as log:
            result=subprocess.run(command,cwd=ROOT,env=test_env,stdout=log,stderr=subprocess.STDOUT)
        assert result.returncode==0,'ExternalBusinessTest failed; inspect local log'
        report=ROOT/'auth-service/target/surefire-reports/TEST-edu.cinema.auth.ExternalBusinessTest.xml'
        suite=ET.parse(report).getroot()
        assert suite.get('tests')=='3' and all(suite.get(k)=='0' for k in ['failures','errors','skipped'])
        # Store only sanitized result metadata, never a full XML environment dump.
        external={'tests':3,'passed':3,'failures':0,'errors':0,'skipped':0,
            'cases':[case.get('name') for case in suite.findall('testcase')]}
    finally:
        for child in reversed(children):
            child.terminate()
            try:child.wait(timeout=10)
            except subprocess.TimeoutExpired:child.kill();child.wait(timeout=5)
        for stream in streams:stream.close()
    for path in out.glob('member4-*.log'):
        content=path.read_text(encoding='utf-8',errors='replace')
        assert all(secret not in content for secret in hidden),'Sensitive values in '+path.name
    result={'timestamp':datetime.now(timezone(timedelta(hours=8))).isoformat(),'result':'PASS_WITH_KNOWN_PEER_ISSUES' if findings else 'PASS',
        'knownPeerIssues':findings,
        'peerBranch':'feat/member4-orders','peerCommit':'d758ddd','checks':checks,'externalJUnit':external,
        'scope':'Actual auth JWT + peer order Boot3.2.9 JAR with -Pmember2, local+member2 profiles, H2 real order transactions, in-memory locks, stub schedule, MQ disabled',
        'sensitiveLogCheck':'PASS','notVerified':['real MySQL/replica','Redis Lua','RabbitMQ timeout','real schedule lifecycle','Shiro ticket redemption','browser/Nginx/Docker']}
    (out/'member4-integration-result.json').write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf-8')
    print(f'{result["result"]}: {len(checks)} HTTP observations, {len(findings)} known peer mismatches; 3 ExternalBusinessTest passed (zero skipped)')

if __name__=='__main__':main()
