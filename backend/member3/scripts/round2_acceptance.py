from runtime import port as mapped_port, settings, evidence_dir
"""Local-only round-two container acceptance. Preserves DB and restores faulted services."""
import argparse
import collections
import http.cookiejar
import http.client
import json
import os
from pathlib import Path
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

ROOT=Path(__file__).resolve().parents[1]
BASE=['docker','compose','-f','docker-compose.yml','-f','compose.dual.yml','-f','compose.mock.yml','--profile','apps','--profile','dual','--profile','mock']
HTTP=urllib.request.build_opener(urllib.request.ProxyHandler({}),urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
def req(port,path,method='GET',body=None,form=None):
    headers={}
    data=None
    if body is not None: data=json.dumps(body,ensure_ascii=False).encode();headers['Content-Type']='application/json'
    if form is not None: data=urllib.parse.urlencode(form).encode();headers['Content-Type']='application/x-www-form-urlencoded'
    request=urllib.request.Request(f'http://127.0.0.1:{mapped_port(port)}{path}',data=data,method=method,headers=headers)
    try: response=HTTP.open(request,timeout=12)
    except urllib.error.HTTPError as error: response=error
    raw=response.read().decode()
    try: result=json.loads(raw)
    except json.JSONDecodeError: result=raw[:300]
    return {'http':response.status,'body':result,'instance':response.headers.get('X-Schedule-Instance'),'blocked':response.headers.get('X-Sentinel-Blocked')}
def ok(response,code=200):
    assert response['http']==code,response
    return response['body']
def docker(*args):
    result=subprocess.run(BASE+list(args),cwd=ROOT,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,encoding='utf-8',errors='replace')
    if result.returncode: raise RuntimeError(result.stdout[-1800:])
def wait(check,timeout=45):
    end=time.monotonic()+timeout
    while time.monotonic()<end:
        try:
            value=check()
            if value:return value
        except (AssertionError,urllib.error.URLError,TimeoutError,http.client.HTTPException,OSError):pass
        time.sleep(1)
    raise AssertionError('condition not reached')
def instances(n):
    values=ok(req(8082,'/demo/instances'))
    return values if len(values)==n else None
def calls(count):
    results=[]
    for _ in range(count):
        response=req(8082,'/demo/showtimes');ok(response);results.append(response['instance']);time.sleep(.35)
    return dict(collections.Counter(results))
def nacos():
    before=wait(lambda:instances(2))
    hits=calls(12);assert set(hits)=={'schedule-a','schedule-b'},hits
    movie=ok(req(8081,'/api/admin/movies','POST',{'title':'round2 shared '+uuid.uuid4().hex[:8],'duration':120,'genre':'test'}),201)
    through_b=ok(req(8085,f'/api/admin/movies/{movie["id"]}'));assert movie==through_b
    updated=ok(req(8085,f'/api/admin/movies/{movie["id"]}','PUT',{'title':movie['title']+' updated','duration':120,'genre':'test'}))
    assert ok(req(8081,f'/api/admin/movies/{movie["id"]}'))==updated
    try:
        docker('stop','schedule-b');remaining=wait(lambda:instances(1));single=calls(6);assert set(single)=={'schedule-a'}
    finally:docker('start','schedule-b')
    after=wait(lambda:instances(2));recovered=calls(12);assert set(recovered)=={'schedule-a','schedule-b'}
    return dict(before=before,hits=hits,sharedMovie=updated,sameDataOnB=through_b,remaining=remaining,singleHits=single,after=after,recoveredHits=recovered)
def circuit():
    path='/demo/circuit-experiment'
    normal=req(8082,path);ok(normal)
    failures=[req(8082,path+'?fail=true') for _ in range(3)]
    assert all(r['http']==503 and not r['blocked'] for r in failures),failures
    blocked=req(8082,path);assert blocked['blocked']=='degrade',blocked
    time.sleep(3.4)
    probe=req(8082,path);ok(probe);assert not probe['blocked']
    restored=req(8082,path);ok(restored)
    return dict(normal=normal,failures=failures,openBlocked=blocked,halfOpenSuccessfulProbe=probe,closedNormal=restored)
def roles():return {label:ok(req(port,'/internal/coordinator/status')) for label,port in [('coordinator-a',8083),('coordinator-b',8084)]}
def leader():
    values=roles();leaders=[name for name,v in values.items() if v['role']=='LEADER']
    return (leaders[0],values) if len(leaders)==1 else None
def state():return ok(req(8090,'/demo/mock-orders/state'))
def mock():
    wait(lambda:leader());wait(lambda:state()['repairEffects']==3)
    initial=state();assert initial['repairEffects']==3
    audit_initial=initial['audit']
    stable_leader,_=wait(leader)
    baseline=len(audit_initial);time.sleep(7)
    stable_calls=state()['audit'][baseline:]
    expected='A' if stable_leader=='coordinator-a' else 'B'
    assert stable_calls and {a['caller'] for a in stable_calls}=={expected},stable_calls
    request_id=audit_initial[0]['requestId']
    replay=req(8090,'/internal/orders/reconcile','POST',{'batchSize':100,'requestId':request_id});ok(replay)
    assert state()['repairEffects']==3
    transitions=[]
    for action in ('stop','kill'):
        old,before=wait(leader)
        try:
            docker(action,old)
            other='coordinator-b' if old=='coordinator-a' else 'coordinator-a'
            port=8084 if other=='coordinator-b' else 8083
            wait(lambda:ok(req(port,'/internal/coordinator/status'))['role']=='LEADER')
            time.sleep(4)
            assert ok(req(port,'/internal/coordinator/status'))['lastSuccessfulRequestId']
            transitions.append({'action':action,'oldLeader':old,'newLeader':other})
        finally:docker('start',old)
        wait(leader);time.sleep(2)
    try:
        docker('stop','zookeeper')
        wait(lambda:all(v['role']=='FOLLOWER' for v in roles().values()))
        count=len(state()['audit']);time.sleep(7);after_count=len(state()['audit']);assert count==after_count,(count,after_count)
        readiness={p:req(p,'/actuator/health/readiness')['http'] for p in (8083,8084)}
        assert all(code==503 for code in readiness.values()),readiness
    finally:docker('start','zookeeper')
    wait(leader);time.sleep(4)
    final=state();assert len(final['audit'])>after_count;assert final['repairEffects']==3
    return dict(initial=initial,stableLeaderCalls=stable_calls,replay=replay,transitions=transitions,disconnectedAuditCount=count,afterWaitingAuditCount=after_count,disconnectedReadiness=readiness,restoredRoles=roles(),final=final)
def dashboard():
    env=settings()
    ok(req(8858,'/auth/login','POST',form={'username':env['SENTINEL_USERNAME'],'password':env['SENTINEL_PASSWORD']}))
    ok(req(8081,'/api/showtimes'))
    def machine():
        apps=ok(req(8858,'/app/briefinfos.json'))['data']
        # Match the current schedule container address through Docker network inspection.
        out=subprocess.check_output(BASE+['ps','-q','schedule'],cwd=ROOT,text=True).strip()
        ip=subprocess.check_output(['docker','inspect','-f','{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}',out],text=True).strip()
        return next((m for a in apps if a['app']=='cinema-schedule-service' for m in a['machines'] if m['ip']==ip and m['healthy']),None)
    m=wait(machine)
    path='/v1/flow/rules?'+urllib.parse.urlencode({'app':'cinema-schedule-service','ip':m['ip'],'port':m['port']})
    rules=ok(req(8858,path))['data'];rule=next(r for r in rules if r['resource']=='showtimes-query');assert rule['count']==5
    try:
        changed=ok(req(8858,'/v1/flow/save.json','PUT',form={'id':rule['id'],'count':0}));assert changed['success'],changed
        time.sleep(1);blocked=[req(8081,'/api/showtimes') for _ in range(4)];assert all(r['http']==429 for r in blocked)
    finally:docker('restart','schedule')
    wait(lambda:req(8081,'/actuator/health/readiness')['http']==200)
    time.sleep(2);normal=req(8081,'/api/showtimes');ok(normal)
    # Query the client's actual rules through Dashboard again, not its old repository snapshot.
    def restored_rules():
        value=ok(req(8858,path))
        rules=value.get('data') or []
        return rules if any(r['resource']=='showtimes-query' and r['count']==5 for r in rules) else None
    restored=wait(restored_rules)
    return dict(machine=m,before=rules,changed=changed,blockedHttp=[r['http'] for r in blocked],afterRestart=restored,normalHttp=normal['http'])
def business():
    from datetime import datetime,timedelta
    failures=[]
    for body in ({'title':'x'*201,'duration':120,'genre':'x'},{'title':'x','duration':601,'genre':'x'}):
        response=req(8081,'/api/admin/movies','POST',body);ok(response,400);failures.append(response)
    response=req(8081,'/api/admin/cinemas/1/halls','POST',{'name':'huge','rowsCount':101,'seatsPerRow':100});ok(response,400);failures.append(response)
    movie=ok(req(8081,'/api/admin/movies','POST',{'title':'round2 business '+uuid.uuid4().hex[:8],'duration':120,'genre':'test'}),201)
    hall=ok(req(8081,'/api/admin/cinemas/1/halls','POST',{'name':'round2 '+uuid.uuid4().hex[:8],'rowsCount':2,'seatsPerRow':3}),201)
    start=(datetime.now()+timedelta(days=20)).replace(microsecond=0)
    body={'movieId':movie['id'],'hallId':hall['id'],'startTime':start.isoformat(),'price':35}
    for bad in (dict(body,price=1.001),dict(body,price=-1),dict(body,startTime='2020-01-01T10:00:00')):
        response=req(8081,'/api/admin/showtimes','POST',bad);ok(response,400);failures.append(response)
    st=ok(req(8081,'/api/admin/showtimes','POST',body),201)
    assert req(8081,f'/api/showtimes/{st["id"]}')["http"] == 404  # V3 starts NOT_OPEN
    rejected=req(8081,f'/api/admin/showtimes/{st["id"]}','PUT',dict(body,startTime=(start+timedelta(hours=3)).isoformat()));ok(rejected,503)
    unchanged=ok(req(8081,f'/api/admin/showtimes/{st["id"]}'));assert unchanged['startTime']==st['startTime']
    assert req(8081,f'/api/admin/movies/{movie["id"]}/unlist','POST')["http"] in (200,202)
    hiddenMovie=req(8081,f'/api/movies/{movie["id"]}');ok(hiddenMovie,404)
    hiddenShow=req(8081,f'/api/showtimes/{st["id"]}');ok(hiddenShow,404)
    admin=ok(req(8081,f'/api/admin/showtimes/{st["id"]}'));assert admin['status'] in ('CANCELLING','CANCELLED')
    return dict(invalidInputs=failures,orderUpdateBlocked=rejected,unchanged=unchanged,publicMovie=hiddenMovie,publicShowtime=hiddenShow,adminPreserves=admin)

if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('phase',choices=['business','nacos','circuit','mock','dashboard']);args=parser.parse_args()
    phase=globals()[args.phase]
    report={'phase':args.phase,'environment':'Docker Compose / shared MySQL 8.4 / loopback HTTP','started':time.strftime('%Y-%m-%d %H:%M:%S')}
    try:report['result']=phase();report['status']='PASS'
    except Exception as exc:report['status']='FAIL';report['error']=str(exc);raise
    finally:
        path=evidence_dir('round2')/f'{args.phase}-{time.strftime("%H%M%S")}.json'
        path.write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8');print(str(path),report['status'])
