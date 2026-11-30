from runtime import port as mapped_port, evidence_dir
"""Round-three real MySQL/HTTP-Mock/ZooKeeper acceptance. Creates only isolated fixtures; never clears data."""
from pathlib import Path
from datetime import datetime,timedelta
import subprocess,json,time,uuid,urllib.request,urllib.error,http.client

ROOT=Path(__file__).resolve().parents[1]
DOCKER=['docker','compose','-f','docker-compose.yml','-f','compose.mock.yml','-f','compose.round3-mock.yml','--profile','apps','--profile','mock']
HTTP=urllib.request.build_opener(urllib.request.ProxyHandler({}))
def req(port,path,method='GET',body=None,headers=None):
    h={'Content-Type':'application/json'};h.update(headers or {})
    request=urllib.request.Request(f'http://127.0.0.1:{mapped_port(port)}{path}',data=None if body is None else json.dumps(body).encode(),method=method,headers=h)
    try:r=HTTP.open(request,timeout=20)
    except urllib.error.HTTPError as ex:r=ex
    raw=r.read().decode()
    try:body=json.loads(raw) if raw else None
    except json.JSONDecodeError:body=raw
    return {'http':r.status,'body':body,'operationId':r.headers.get('X-Operation-Id')}
def ok(r,code=200):assert r['http']==code,r;return r['body']
def wait(check,seconds=60):
    end=time.monotonic()+seconds
    while time.monotonic()<end:
        try:
            value=check()
            if value:return value
        except (urllib.error.URLError,http.client.HTTPException,TimeoutError,OSError):pass
        time.sleep(1)
    raise AssertionError('condition not reached')
def docker(*args):subprocess.run(DOCKER+list(args),cwd=ROOT,check=True,stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
def sql(statement):
    result=subprocess.run(DOCKER+['exec','-T','mysql','sh','-c','exec mysql --default-character-set=utf8mb4 -uroot --password="$MYSQL_ROOT_PASSWORD" --batch --skip-column-names cinema_schedule'],cwd=ROOT,input=statement.encode(),stdout=subprocess.PIPE,stderr=subprocess.PIPE)
    assert result.returncode==0,result.stderr.decode(errors='replace');return result.stdout.decode()
def roles():return {label:ok(req(port,'/internal/coordinator/status')) for label,port in [('coordinator-a',8083),('coordinator-b',8084)]}
def movie():return ok(req(8081,'/api/admin/movies','POST',{'title':'round3 '+uuid.uuid4().hex[:8],'duration':120,'genre':'test'}),201)
def hall():return ok(req(8081,'/api/admin/cinemas/1/halls','POST',{'name':'round3 '+uuid.uuid4().hex[:8],'rowsCount':2,'seatsPerRow':3}),201)
START=(datetime.now()+timedelta(days=35)).replace(hour=10,minute=0,second=0,microsecond=0)
def body(movie,hall,hour=0):return {'movieId':movie['id'],'hallId':hall['id'],'startTime':(START+timedelta(hours=hour)).isoformat(),'price':35}
def create(movie,hall,hour=0):return ok(req(8081,'/api/admin/showtimes','POST',body(movie,hall,hour)),201)
def st(id):return ok(req(8081,f'/internal/showtimes/{id}'))
def progress(op):return ok(req(8081,f'/api/admin/operations/{op}'))
def initialize_open(value):
    initialized=ok(req(8081,f'/api/admin/showtimes/{value["id"]}/initialize','POST',{'operationId':str(uuid.uuid4()),'version':value['version']}))
    assert initialized['initializationMode']=='MOCK' and initialized['saleStatus']=='NOT_OPEN'
    opened=ok(req(8081,f'/api/admin/showtimes/{value["id"]}/open','POST',{'operationId':str(uuid.uuid4()),'version':initialized['version']}))
    assert opened['saleStatus']=='OPEN';return opened
def fixture(id,scenario='orders',fail=0):return ok(req(8090,f'/demo/mock-orders/showtimes/{id}/fixtures','POST',{'scenario':scenario,'failCancel':fail,'paidAmount':'42.50'}))
def order_state(id):return ok(req(8090,f'/demo/mock-orders/showtimes/{id}'))

def run(report):
    m=movie();h=hall();h2=hall();seats=ok(req(8081,f'/internal/halls/{h["id"]}/seats'));assert len(seats)==6 and len({s['seatId'] for s in seats})==6
    assert seats==ok(req(8081,f'/api/halls/{h["id"]}/seats'))
    first=create(m,h);assert first['saleStatus']=='NOT_OPEN' and first['initializationMode']=='NONE'
    assert req(8081,f'/api/showtimes/{first["id"]}')['http']==404
    assert req(8081,f'/api/admin/showtimes/{first["id"]}/open','POST',{'operationId':str(uuid.uuid4()),'version':0})['http']==409
    conflict=body(m,h);conflict['startTime']=(START+timedelta(hours=2,minutes=14)).isoformat();assert req(8081,'/api/admin/showtimes','POST',conflict)['http']==409
    adjacent=body(m,h);adjacent['startTime']=(START+timedelta(hours=2,minutes=15)).isoformat();second=ok(req(8081,'/api/admin/showtimes','POST',adjacent),201)
    first=initialize_open(first);assert req(8081,f'/api/showtimes/{first["id"]}')['http']==200
    assert req(8081,f'/api/admin/halls/{h["id"]}','PUT',{'name':h['name'],'rowsCount':3,'seatsPerRow':3})['http']==409
    started=create(m,h2);ended=create(m,h2,5)
    now=datetime.now().replace(microsecond=0)
    sql(f"UPDATE showtime SET start_time='{(now-timedelta(minutes=30)).isoformat(sep=' ')}',end_time='{(now+timedelta(minutes=90)).isoformat(sep=' ')}' WHERE id={started['id']}; UPDATE showtime SET start_time='{(now-timedelta(hours=4)).isoformat(sep=' ')}',end_time='{(now-timedelta(hours=2)).isoformat(sep=' ')}',status='FINISHED',sale_status='CLOSED' WHERE id={ended['id']};")
    fixture(first['id'],fail=100);fixture(started['id']);fixture(ended['id'])
    op=str(uuid.uuid4());unlist=req(8081,f'/api/admin/movies/{m["id"]}/unlist','POST',headers={'X-Operation-Id':op});ok(unlist,202)
    pending=st(first['id']);assert pending['status']=='CANCELLING' and pending['saleStatus']=='CLOSED'
    assert st(second['id'])['status']=='CANCELLED';assert st(started['id'])['status']=='SCHEDULED';assert st(ended['id'])['status']=='FINISHED'
    assert order_state(first['id'])['refundEffects']==0
    replay_pending=req(8081,f'/api/admin/movies/{m["id"]}/unlist','POST',headers={'X-Operation-Id':op});ok(replay_pending,202)
    before_roles=roles();old=next(name for name,value in before_roles.items() if value['role']=='LEADER');other='coordinator-b' if old=='coordinator-a' else 'coordinator-a';other_port=8084 if other=='coordinator-b' else 8083
    try:
        docker('kill',old)
        wait(lambda:ok(req(other_port,'/internal/coordinator/status'))['role']=='LEADER')
        fixture(first['id'],fail=0)
        wait(lambda:st(first['id'])['status']=='CANCELLED')
        wait(lambda:progress(op)['status']=='SUCCEEDED')
        completed=order_state(first['id']);assert completed['refundEffects']==1 and completed['cancelEffects']==1 and completed['voidEffects']==1 and float(completed['refundedTotal'])==42.50
        ok(req(8081,f'/api/admin/movies/{m["id"]}/unlist','POST',headers={'X-Operation-Id':op}))
        ok(req(8081,f'/api/admin/operations/{op}/retry','POST'));assert order_state(first['id'])==completed
    finally:docker('start',old)
    assert order_state(started['id'])['refundEffects']==0 and order_state(ended['id'])['refundEffects']==0
    assert req(8081,'/api/admin/showtimes','POST',body(m,h,10))['http']==409
    report['cancellation']={'operationId':op,'pendingSnapshot':pending,'progress':progress(op),'mockEffects':completed,'beforeRoles':before_roles,'takeover':other,'historyStarted':st(started['id']),'historyFinished':st(ended['id'])}
    report['seats']={'hallId':h['id'],'seats':seats,'stableAfterCancellation':ok(req(8081,f'/internal/halls/{h["id"]}/seats'))==seats}
    m2=movie();h3=hall();mutable=initialize_open(create(m2,h3))
    changed=body(m2,h3,5);changed['price']=38.50
    modified=ok(req(8081,f'/api/admin/showtimes/{mutable["id"]}','PUT',changed,{'X-Operation-Id':str(uuid.uuid4()),'If-Match':str(mutable['version'])}));assert modified['saleStatus']=='OPEN' and modified['initializationMode']=='MOCK'
    fixture(modified['id']);bad=body(m2,h3,8)
    blocked_op=str(uuid.uuid4())
    blocked=req(8081,f'/api/admin/showtimes/{modified["id"]}','PUT',bad,{'X-Operation-Id':blocked_op,'If-Match':str(modified['version'])});assert blocked['http']==409
    unchanged=st(modified['id']);assert unchanged['startTime']==modified['startTime'] and unchanged['price']==modified['price']
    report['update']={'modified':modified,'ordersBlock':blocked,'unchanged':unchanged}
    ok(req(8081,f'/api/admin/showtimes/{modified["id"]}/cancel','POST',headers={'X-Operation-Id':str(uuid.uuid4())}))
    report['update']['supersededOperation']=progress(blocked_op);assert report['update']['supersededOperation']['status']=='SUPERSEDED'
    m3=movie();h4=hall();anomaly=create(m3,h4);fixture(anomaly['id'],'redeemed');review_op=str(uuid.uuid4())
    ok(req(8081,f'/api/admin/movies/{m3["id"]}/unlist','POST',headers={'X-Operation-Id':review_op}),202)
    assert st(anomaly['id'])['status']=='CANCELLING' and progress(review_op)['status']=='MANUAL_REVIEW';assert order_state(anomaly['id'])['refundEffects']==0
    report['manualReview']={'operationId':review_op,'progress':progress(review_op),'mock':order_state(anomaly['id'])}
    report['createdIds']={'movies':[m['id'],m2['id'],m3['id']],'showtimes':[first['id'],second['id'],started['id'],ended['id'],modified['id'],anomaly['id']]}

if __name__=='__main__':
    report={'environment':'real Docker MySQL/Nacos/ZooKeeper; HTTP order simulator MOCK; not formal order integration','started':datetime.now().isoformat()}
    try:run(report);report['status']='PASS'
    except Exception as ex:report['status']='FAIL';report['error']=str(ex);raise
    finally:
        target=evidence_dir('round3')/f'acceptance-{datetime.now():%H%M%S}.json';target.write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8');print(report['status'],target.name)
