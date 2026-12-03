from pathlib import Path
import json,subprocess,urllib.request,urllib.error,urllib.parse,http.cookiejar,secrets,datetime,time,concurrent.futures
import argparse,shutil
parser=argparse.ArgumentParser(description="接口修复的隔离环境验收；会建立测试账号/电影/场次并修改测试数据")
parser.add_argument('--fixture-environment',action='store_true',required=True,help='确认目标为compose.interface-check.yaml建立的隔离测试项目')
parser.parse_args()
R=Path(__file__).resolve().parents[1]
OUT=R/'docs/evidence/interface-linkup-20261203';OUT.mkdir(parents=True,exist_ok=True)
DOCKER=shutil.which('docker')
if not DOCKER:raise SystemExit('docker not found in PATH')
label=subprocess.check_output([DOCKER,'inspect','--format','{{index .Config.Labels "com.docker.compose.project"}}','cinema-interface-20261203-mysql-1'],text=True).strip()
if label!='cinema-interface-20261203':raise SystemExit('refuse fixture writes outside isolated project')
EVIDENCE=OUT/('http-results-'+datetime.datetime.now().strftime('%Y%m%d-%H%M%S')+'.json')
ENV=dict(line.split('=',1) for line in (R/'deploy/.env').read_text().splitlines() if '=' in line)
G='http://127.0.0.1:28080';S='http://127.0.0.1:28083';O='http://127.0.0.1:28084'
RESULT=[]
def sql(s):
 p=subprocess.run([DOCKER,'exec','-i','cinema-interface-20261203-mysql-1','sh','-c','MYSQL_PWD="$MYSQL_PASSWORD" exec mysql -ucinema --batch --skip-column-names cinema'],input=s.encode(),capture_output=True)
 if p.returncode: raise RuntimeError(p.stderr.decode(errors='replace'))
 return p.stdout.decode().strip()
def record(name,ok,detail=None):
 RESULT.append({'case':name,'passed':bool(ok),'detail':detail})
 EVIDENCE.write_text(json.dumps({'environment':'isolated Docker Compose; real MySQL 8.4.13, Redis 7.4, RabbitMQ 4.2, Nginx 1.28, JWT 1.2.0, Shiro 3.0.2; ES/Nacos/ZK excluded','timestamp':datetime.datetime.now().isoformat(),'checks':RESULT},ensure_ascii=False,indent=2),encoding='utf-8')
 print(name,'PASS' if ok else 'FAIL',flush=True)
 assert ok,(name,detail)
def req(path,method='GET',data=None,token=None,headers=None,base=G,opener=None,form=False):
 h={'X-Trace-Id':'linkup-'+secrets.token_hex(4)}
 if token:h['Authorization']='Bearer '+token
 if headers:h.update(headers)
 if data is not None:
  h['Content-Type']='application/x-www-form-urlencoded' if form else 'application/json'
  raw=(urllib.parse.urlencode(data) if form else json.dumps(data)).encode()
 else:raw=None
 request=urllib.request.Request(base+path,data=raw,headers=h,method=method)
 try:
  response=(opener.open(request,timeout=25) if opener else urllib.request.urlopen(request,timeout=25))
 except urllib.error.HTTPError as e:response=e
 raw=response.read().decode(errors='replace')
 try:body=json.loads(raw)
 except ValueError:body=raw
 return response.status,body
suffix=secrets.token_hex(3);pw='Test-'+secrets.token_urlsafe(20)
def account(role):
 name='linkup_'+role+'_'+suffix
 code,body=req('/api/auth/register','POST',{'username':name,'password':pw});assert code==201,(code,body)
 if role=='admin':sql("UPDATE cinema_user SET role_code='ADMIN' WHERE username='"+name+"';")
 code,body=req('/api/auth/login','POST',{'username':name,'password':pw});assert code==200
 return body['accessToken']
admin=account('admin');user=account('user');record('real-jwt-login-and-admin-fixture',True)
jar=http.cookiejar.CookieJar();checker=urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))
code,body=req('/ticket-admin/api/login','POST',{'username':'checker01','password':ENV['CHECKER_PASSWORD']},opener=checker,form=True)
record('shiro-login-session-through-nginx',code==200 and body.get('authenticated') is True and any(c.name=='JSESSIONID' for c in jar))
code,movie=req('/api/admin/movies','POST',{'title':'Interface '+suffix,'duration':120,'genre':'integration','description':'isolated fixture'},admin);assert code==201,(code,movie)
mid=movie['id'];counter=0
def show(new_movie=None):
 global counter
 counter+=1
 c,h=req('/api/admin/cinemas/1/halls','POST',{'name':f'linkup-{suffix}-{counter}','rowsCount':1,'seatsPerRow':3},admin);assert c==201,(c,h)
 start=(datetime.datetime.now()+datetime.timedelta(minutes=90)).isoformat(timespec='seconds')
 c,s=req('/api/admin/showtimes','POST',{'movieId':new_movie or mid,'hallId':h['id'],'startTime':start,'price':35},admin);assert c==201,(c,s)
 if counter==1:
  stored=sql(f"SELECT DATE_FORMAT(start_time,'%Y-%m-%dT%H:%i:%s') FROM cinema_schedule.showtime WHERE id={s['id']};")
  record('shanghai-http-database-time-roundtrip',stored==s['startTime'],{'http':s['startTime'],'database':stored})
 return s

def initialize(s):
 c,v=req(f"/api/admin/showtimes/{s['id']}/initialize",'POST',{'operationId':f'init-{suffix}-{s["id"]}','version':s['version']},admin);assert c==200,(c,v)
 c,v=req(f"/api/admin/showtimes/{s['id']}/open",'POST',{'operationId':f'open-{suffix}-{s["id"]}','version':v['version']},admin);assert c==200,(c,v)
 return v

def seat_list(s,base=G):return req(f"/api/showtimes/{s['id']}/seats",base=base)
def buy(s,seat):
 c,b=req('/api/orders','POST',{'showtimeId':s['id'],'seatId':seat['seatId']},user,{'Idempotency-Key':'linkup-'+secrets.token_hex(10)});assert c==201,(c,b)
 return b

def pay(order):
 c,b=req('/api/orders/'+order['orderNo']+'/simulate-payment','POST',{},user);assert c==200,(c,b)
 return b

def check(s,ticket):return req('/ticket-admin/api/checkin','POST',{'ticketCode':ticket,'showtimeId':s['id'],'idempotencyKey':'check-'+secrets.token_hex(6)},opener=checker)
# Uninitialized public requests are hidden through both entries.
s=show()
record('not-open-seat-query-hidden-both-entries',seat_list(s)[0]==404 and seat_list(s,S)[0]==404)
s=initialize(s)
c,ss=seat_list(s);c2,ss2=seat_list(s,S)
record('real-seat-ids-and-occupancy-through-both-services',c==c2==200 and len(ss)==3 and ss==ss2 and all(x['showtimeSeatId']>0 and x['seatNo']==x['seatCode'] for x in ss),{'seats':ss})
path=f"/internal/orders/showtimes/{s['id']}/seats"
record('internal-seat-route-rejects-user-jwt',req(path,token=user,base=O)[0]==401)
record('internal-seat-route-accepts-service-identity',req(path,token=ENV['ORDER_SERVICE_BEARER_TOKEN'],base=O)[0]==200)
# Simulate missing initialization by reversible fixture update, never delete history.
row=ss[0]['showtimeSeatId'];sid=ss[0]['seatId'];sql(f'UPDATE showtime_seat SET seat_id=seat_id+1000000 WHERE id={row};')
try:record('missing-initialization-is409-not-available',seat_list(s)[0]==409 and seat_list(s,S)[0]==409)
finally:sql(f'UPDATE showtime_seat SET seat_id={sid} WHERE id={row};')
pending=buy(s,ss[0]);paid=pay(buy(s,ss[1]));ticket=paid['ticketCode']
code,occupied=seat_list(s);record('held-and-sold-real-occupancy',code==200 and [x['status'] for x in occupied]==['HELD','SOLD','AVAILABLE'])
operation='unlist-'+suffix
c,b=req(f'/api/admin/movies/{mid}/unlist','POST',{},admin,{'X-Operation-Id':operation})
record('movie-unlist-cancels-pending-refunds-paid',c==200,{'status':c})
c,progress=req('/api/admin/operations/'+operation,token=admin)
record('operation-progress-routed-through-nginx',c==200 and progress['status']=='SUCCEEDED',progress)
record('operation-progress-rejects-ordinary-user',req('/api/admin/operations/'+operation,token=user)[0]==403)
state=sql(f"SELECT o.status,t.status,t.checked_in FROM orders o JOIN ticket t ON t.order_id=o.id WHERE o.order_no='{paid['orderNo']}';")
record('refund-keeps-ticket-and-terminal-order',state=='REFUNDED\tVOIDED\t0',{'database':state})
record('pending-order-cancelled',sql(f"SELECT status FROM orders WHERE order_no='{pending['orderNo']}';")=='CANCELLED')
record('released-refunded-seat',sql(f'SELECT status FROM showtime_seat WHERE id={ss[1]["showtimeSeatId"]};')=='AVAILABLE')
record('repeated-unlist-no-second-refund',req(f'/api/admin/movies/{mid}/unlist','POST',{},admin,{'X-Operation-Id':operation})[0]==200 and sql(f"SELECT COUNT(*) FROM refund_record WHERE order_no='{paid['orderNo']}';")=='1')
record('operation-retry-route-present',req('/api/admin/operations/'+operation+'/retry','POST',{},admin)[0]==200)
record('cancelled-seat-query-hidden',seat_list(s)[0]==404 and seat_list(s,S)[0]==404)
record('refunded-ticket-checkin-rejected',check(s,ticket)[1]['status']!='SUCCESS')
record('admin-history-still-visible',req('/api/admin/showtimes/'+str(s['id']),token=admin)[1]['status']=='CANCELLED')
# New active movie for time-window and refund-v-checkin cases.
c,newmovie=req('/api/admin/movies','POST',{'title':'Checkin '+suffix,'duration':120,'genre':'integration'},admin);assert c==201
mid=newmovie['id']
s=initialize(show());c,ss=seat_list(s);paid=pay(buy(s,ss[0]));ticket=paid['ticketCode']
record('window-too-early',check(s,ticket)[1]['status']=='CHECKIN_TOO_EARLY')
sql(f"UPDATE cinema_schedule.showtime SET start_time=DATE_SUB(NOW(),INTERVAL 16 MINUTE),end_time=DATE_ADD(NOW(),INTERVAL 1 HOUR) WHERE id={s['id']};")
record('window-too-late',check(s,ticket)[1]['status']=='CHECKIN_TOO_LATE')
sql(f"UPDATE cinema_schedule.showtime SET start_time=DATE_SUB(NOW(),INTERVAL 1 MINUTE),end_time=DATE_ADD(NOW(),INTERVAL 1 HOUR) WHERE id={s['id']};")
for status in ['CANCELLING','CANCELLED','FINISHED']:
 sql(f"UPDATE cinema_schedule.showtime SET status='{status}' WHERE id={s['id']};")
 record('checkin-blocked-'+status,check(s,ticket)[1]['status']=='SHOWTIME_NOT_CHECKINABLE')
sql(f"UPDATE cinema_schedule.showtime SET status='SCHEDULED' WHERE id={s['id']};")
record('checkin-success-inside-window',check(s,ticket)[1]['status']=='SUCCESS')
record('checkin-repeat-is-idempotent',check(s,ticket)[1]['status']=='ALREADY_CHECKED_IN')
record('one-checkin-record-one-outbox',sql(f"SELECT COUNT(*) FROM checkin_record WHERE ticket_code='{ticket}';")=='1' and sql(f"SELECT COUNT(*) FROM outbox_event WHERE event_type='TICKET_CHECKED_IN' AND aggregate_id=CONCAT('ticket:',(SELECT id FROM ticket WHERE ticket_code='{ticket}'));")=='1')
# Cancellation requires not-started; place checked ticket fixture back in future within valid window.
sql(f"UPDATE cinema_schedule.showtime SET start_time=DATE_ADD(NOW(),INTERVAL 2 MINUTE),end_time=DATE_ADD(NOW(),INTERVAL 2 HOUR) WHERE id={s['id']};")
c,b=req(f"/api/admin/showtimes/{s['id']}/cancel",'POST',{},admin,{'X-Operation-Id':'manual-'+suffix,'If-Match':str(s['version'])})
record('checked-in-cancellation-manual-review',c==202 and b['status']=='CANCELLING',{'http':c,'showtimeStatus':b.get('status')})
record('checked-in-order-no-refund',sql(f"SELECT status FROM orders WHERE order_no='{paid['orderNo']}';")=='PAID' and sql(f"SELECT COUNT(*) FROM refund_record WHERE order_no='{paid['orderNo']}';")=='0')
# Concurrent real HTTP transactions against same MySQL primary.
for i in range(5):
 s=initialize(show());c,ss=seat_list(s);paid=pay(buy(s,ss[0]));ticket=paid['ticketCode']
 sql(f"UPDATE cinema_schedule.showtime SET start_time=DATE_ADD(NOW(),INTERVAL 2 MINUTE),end_time=DATE_ADD(NOW(),INTERVAL 2 HOUR) WHERE id={s['id']};")
 with concurrent.futures.ThreadPoolExecutor(2) as pool:
  f=pool.submit(check,s,ticket)
  g=pool.submit(req,f"/api/admin/showtimes/{s['id']}/cancel",'POST',{},admin,{'X-Operation-Id':f'race-{suffix}-{i}','If-Match':str(s['version'])})
  cr=f.result();ca=g.result()
 facts=sql(f"SELECT o.status,t.status,t.checked_in,(SELECT COUNT(*) FROM refund_record r WHERE r.order_no=o.order_no) FROM orders o JOIN ticket t ON t.order_id=o.id WHERE o.order_no='{paid['orderNo']}';")
 ok=facts in ('PAID\tVALID\t1\t0','REFUNDED\tVOIDED\t0\t1')
 record(f'mysql-refund-checkin-race-{i+1}',ok,{'facts':facts,'checkin':cr[1].get('status'),'cancelHttp':ca[0]})
print('TOTAL',len(RESULT),'PASSED',sum(x['passed'] for x in RESULT),flush=True)
