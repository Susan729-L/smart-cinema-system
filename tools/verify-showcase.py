from pathlib import Path
import json,urllib.request,urllib.error,urllib.parse,secrets,datetime,subprocess,time,decimal,concurrent.futures
from http.cookiejar import CookieJar
import argparse,shutil
parser=argparse.ArgumentParser(description='Run 41 checks against a freshly seeded showroom. Creates real local TEST orders, simulated payments and refunds; use a dedicated fresh project.')
parser.add_argument('--runtime-root',required=True,type=Path)
parser.add_argument('--output',required=True,type=Path)
parser.add_argument('--project',default='cinema-showcase')
parser.add_argument('--base',default='http://127.0.0.1:8086')
args=parser.parse_args()
root=args.runtime_root.resolve();out=args.output.resolve();out.mkdir(parents=True,exist_ok=True)
project=args.project;base=args.base.rstrip('/');docker=shutil.which('docker')
if not docker:raise SystemExit('docker must be on PATH')
env=dict(l.split('=',1) for l in (root/'.env').read_text(encoding='utf-8-sig').splitlines() if '=' in l and not l.startswith('#'));results=[]
def record(name,ok,detail=None):
 results.append({'case':name,'passed':bool(ok),'detail':detail});print(name,'PASS' if ok else 'FAIL',flush=True)
 (out/'bundle-live-results.json').write_text(json.dumps({'at':datetime.datetime.now().isoformat(),'environment':'clean extracted runtime; new cinema-showcase volumes, real MySQL/Redis/RabbitMQ/Nacos/Sentinel/ZooKeeper/ES/Prometheus','checks':results},ensure_ascii=False,indent=2),encoding='utf-8');assert ok,name

def http(path,method='GET',data=None,token=None,headers=None,opener=None,form=False,urlbase=base):
 h={'X-Trace-Id':'accept-'+secrets.token_hex(5)}
 if token:h['Authorization']='Bearer '+token
 if headers:h.update(headers)
 if data is not None:h['Content-Type']='application/x-www-form-urlencoded' if form else 'application/json'
 raw=None if data is None else (urllib.parse.urlencode(data) if form else json.dumps(data)).encode()
 req=urllib.request.Request(urlbase+path,data=raw,headers=h,method=method)
 try:res=(opener.open(req,timeout=25) if opener else urllib.request.urlopen(req,timeout=25))
 except urllib.error.HTTPError as e:res=e
 raw=res.read().decode(errors='replace')
 try:body=json.loads(raw)
 except ValueError:body=raw
 return res.status,body

def api(path,method='GET',data=None,token=None,headers=None):
 c,b=http(path,method,data,token,headers);assert c in (200,201,202),f'Unexpected {c} at {path}';return b

def sql(query):
 q=subprocess.run([docker,'exec','-i',project+'-mysql-1','sh','-c','MYSQL_PWD="$MYSQL_PASSWORD" exec mysql -ucinema --batch --skip-column-names cinema'],input=query.encode(),capture_output=True);assert q.returncode==0,'SQL probe failed';return q.stdout.decode().strip()

def inside(service,url,method='GET',body=None):
 cmd=[docker,'exec','-i',project+'-'+service+'-1','curl','-fsS','-X',method,'-H','Content-Type: application/json']
 if body is not None:cmd+=['--data-binary','@-']
 q=subprocess.run(cmd+[url],input=None if body is None else json.dumps(body).encode(),capture_output=True)
 if q.returncode:return None
 return json.loads(q.stdout)
admin=api('/api/auth/login','POST',{'username':env['DEMO_ADMIN_USERNAME'],'password':env['DEMO_ADMIN_PASSWORD']})['accessToken'];buyer=api('/api/auth/login','POST',{'username':env['DEMO_BUYER_USERNAME'],'password':env['DEMO_BUYER_PASSWORD']})['accessToken']
record('fresh-generated-accounts-login',True)
movies=api('/api/movies');record('twelve-real-movie-catalog',len(movies)==12)
images=True
for m in movies:
 try:
  response=urllib.request.urlopen(base+m['posterUrl'],timeout=15);images=images and response.headers.get('Content-Type','').startswith('image/') and len(response.read())>3000
 except Exception:images=False
record('all-twelve-posters-served-locally',images)
record('anonymous-order-rejected',http('/api/orders')[0]==401)
record('buyer-admin-stats-rejected',http('/api/admin/statistics',token=buyer)[0]==403)
record('invalid-stat-range-rejected',http('/api/admin/statistics?days=99',token=admin)[0]==400)
shows=api('/api/admin/showtimes',token=admin);record('fresh-boot-initialized-36-showtimes',len(shows)==36 and all(s['saleStatus']=='OPEN' and s['initializationMode']=='FORMAL' and s['initializedVersion']==s['version'] for s in shows))
record('database-shanghai-time-roundtrip',sql("SELECT DATE_FORMAT(start_time,'%Y-%m-%dT%H:%i:%s') FROM cinema_schedule.showtime WHERE id="+str(shows[0]['id'])+';')==shows[0]['startTime'])
jar=CookieJar();checker=urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))
c,b=http('/ticket-admin/api/login','POST',{'username':env['CHECKER_USERNAME'],'password':env['CHECKER_PASSWORD']},opener=checker,form=True);record('shiro-checker-session-login',c==200 and b.get('authenticated') is True and any(x.name=='JSESSIONID' for x in jar))
# First session is within the real check-in window; no clock or order-state SQL edits.
show=min(shows,key=lambda s:s['startTime']);seats=api('/api/showtimes/'+str(show['id'])+'/seats')
record('seat-stable-and-occupancy-ids',len(seats)==40 and all(s['seatId']>0 and s['showtimeSeatId']>0 for s in seats))
def buy(s,seat,key=None):
 return api('/api/orders','POST',{'showtimeId':s['id'],'seatId':seat['seatId']},buyer,{'Idempotency-Key':key or 'accept-'+secrets.token_hex(10)})
def pay(o):return api('/api/orders/'+o['orderNo']+'/simulate-payment','POST',{},buyer)
def check(s,code):return http('/ticket-admin/api/checkin','POST',{'ticketCode':code,'showtimeId':s['id']},opener=checker)
key='idem-'+secrets.token_hex(10);pending=buy(show,seats[0],key);same=buy(show,seats[0],key);record('order-idempotency-no-double-booking',same['orderNo']==pending['orderNo'])
paid=pay(pending);record('simulated-payment-issues-ticket',paid['status']=='PAID' and bool(paid.get('ticketCode')))
record('valid-ticket-checkin-success',check(show,paid['ticketCode'])[1]['status']=='SUCCESS')
record('repeat-checkin-rejected',check(show,paid['ticketCode'])[1]['status']=='ALREADY_CHECKED_IN')
record('checkin-one-record',sql("SELECT COUNT(*) FROM checkin_record WHERE ticket_code='"+paid['ticketCode']+"';")=='1')
o=buy(show,seats[1]);cancelled=api('/api/orders/'+o['orderNo']+'/cancel','POST',{},buyer);record('pending-cancellation-retains-order',cancelled['status']=='CANCELLED' and api('/api/orders/'+o['orderNo'],token=buyer)['status']=='CANCELLED')
# An isolated refund scene, archived after the test so the audience catalog stays at 12.
movie=api('/api/admin/movies','POST',{'title':'退款验收专用场次','duration':90,'genre':'验收','description':'自动化验收数据，测试完成下架','posterUrl':movies[0]['posterUrl']},admin)
hall=api('/api/admin/cinemas/1/halls','POST',{'name':'退款验收厅','rowsCount':1,'seatsPerRow':3},admin)
start=(datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=8))).replace(tzinfo=None)+datetime.timedelta(minutes=20)).isoformat(timespec='seconds')
s=api('/api/admin/showtimes','POST',{'movieId':movie['id'],'hallId':hall['id'],'startTime':start,'price':49},admin)
record('uninitialized-showtime-is-not-public',http('/api/showtimes/'+str(s['id'])+'/seats')[0]==404)
record('opening-before-initialization-rejected',http('/api/admin/showtimes/'+str(s['id'])+'/open','POST',{'operationId':'before-init-'+secrets.token_hex(8),'version':s['version']},admin)[0]==409)
s=api('/api/admin/showtimes/'+str(s['id'])+'/initialize','POST',{'operationId':'init-'+secrets.token_hex(10),'version':s['version']},admin)
s=api('/api/admin/showtimes/'+str(s['id'])+'/open','POST',{'operationId':'open-'+secrets.token_hex(10),'version':s['version']},admin)
ss=api('/api/showtimes/'+str(s['id'])+'/seats');opending=buy(s,ss[0]);refunded=pay(buy(s,ss[1]));operation='cancel-'+secrets.token_hex(10);headers={'X-Operation-Id':operation,'If-Match':str(s['version'])}
c,b=http('/api/admin/showtimes/'+str(s['id'])+'/cancel','POST',{},admin,headers);record('showtime-cancellation-finishes-after-refund',c==200 and b['status']=='CANCELLED')
record('pending-orders-cancelled-by-showtime',api('/api/orders/'+opending['orderNo'],token=buyer)['status']=='CANCELLED')
record('paid-order-refunded',api('/api/orders/'+refunded['orderNo'],token=buyer)['status']=='REFUNDED')
record('original-ticket-retained-and-voided',sql("SELECT status FROM ticket WHERE order_no='"+refunded['orderNo']+"';")=='VOIDED')
record('refunded-ticket-cannot-checkin',check(s,refunded['ticketCode'])[1]['status']=='TICKET_VOIDED')
record('operation-progress-through-gateway',api('/api/admin/operations/'+operation,token=admin)['status']=='SUCCEEDED')
http('/api/admin/showtimes/'+str(s['id'])+'/cancel','POST',{},admin,headers);api('/api/admin/operations/'+operation+'/retry','POST',{},admin)
record('repeated-cancellation-no-extra-refund',sql("SELECT COUNT(*) FROM refund_record WHERE order_no='"+refunded['orderNo']+"';")=='1')
record('refunded-seat-released',sql('SELECT status FROM showtime_seat WHERE id='+str(ss[1]['showtimeSeatId'])+';')=='AVAILABLE')
record('refunded-history-does-not-break-list',any(x['status']=='REFUNDED' for x in api('/api/orders',token=buyer)))
api('/api/admin/movies/'+str(movie['id'])+'/unlist','POST',{},admin,{'X-Operation-Id':'archive-'+secrets.token_hex(10)})
record('audience-catalog-remains-twelve',len(api('/api/movies'))==12)
# A checked-in scene must remain manual review instead of fabricating refund.
op='manual-'+secrets.token_hex(10);c,b=http('/api/admin/showtimes/'+str(show['id'])+'/cancel','POST',{},admin,{'X-Operation-Id':op,'If-Match':str(show['version'])})
record('checked-in-cancellation-is-manual-review',c==202 and b['status']=='CANCELLING' and api('/api/admin/operations/'+op,token=admin)['status']=='MANUAL_REVIEW')
record('checked-in-order-has-no-refund',sql("SELECT COUNT(*) FROM refund_record WHERE order_no='"+paid['orderNo']+"';")=='0')
# Fresh future session checks early rejection without editing schedule/order data.
future=max(shows,key=lambda s:s['startTime']);fs=api('/api/showtimes/'+str(future['id'])+'/seats');futurePaid=pay(buy(future,fs[0]));record('early-checkin-window-enforced',check(future,futurePaid['ticketCode'])[1]['status']=='CHECKIN_TOO_EARLY')
stats=api('/api/admin/statistics?days=7',token=admin);record('seven-day-statistics-are-real',len(stats['daily'])==7 and stats['totals']['orders']==int(sql('SELECT COUNT(*) FROM orders;')))
record('statistics-refund-net-consistent',decimal.Decimal(str(stats['totals']['netAmount']))==decimal.Decimal(str(stats['totals']['paidAmount']))-decimal.Decimal(str(stats['totals']['refundedAmount'])))
record('statistics-checked-in-count',stats['totals']['checkedIn']==int(sql('SELECT COUNT(*) FROM ticket WHERE checked_in=1;')))
# Verify actual outbox -> RabbitMQ -> Elasticsearch, then inject the original old payment as a delayed event.
doc=None
for _ in range(20):
 doc=inside('elasticsearch','http://127.0.0.1:9200/cinema-order-v1/_doc/order-'+refunded['orderNo'])
 if doc and doc.get('_source',{}).get('status')=='REFUNDED':break
 time.sleep(.5)
record('refund-event-indexed-through-real-mq',bool(doc) and doc.get('_source',{}).get('status')=='REFUNDED')
sql("INSERT INTO outbox_event(event_id,aggregate_id,event_type,payload,status) SELECT CONCAT(event_id,'-late-acceptance'),aggregate_id,event_type,payload,'PENDING' FROM outbox_event WHERE event_type='OrderPaid' AND aggregate_id='"+refunded['orderNo']+"' LIMIT 1;")
for _ in range(20):
 if sql("SELECT status FROM outbox_event WHERE event_id LIKE '%-late-acceptance' AND aggregate_id='"+refunded['orderNo']+"';")=='SENT':break
 time.sleep(.5)
time.sleep(1);doc=inside('elasticsearch','http://127.0.0.1:9200/cinema-order-v1/_doc/order-'+refunded['orderNo'])
record('delayed-paid-event-cannot-reverse-refund-index',bool(doc) and doc.get('_source',{}).get('status')=='REFUNDED')
# Real middleware observations.
c,n=http('/nacos/v1/ns/instance/list?serviceName=cinema-schedule-service',urlbase='http://127.0.0.1:'+env.get('NACOS_UI_PORT','8849'));record('schedule-registered-healthy-in-nacos',c==200 and any(x['healthy'] for x in n.get('hosts',[])))
c,prom=http('/api/v1/targets',urlbase='http://127.0.0.1:'+env.get('PROMETHEUS_PORT','9096'));record('prometheus-scrapes-checkin',c==200 and any(t['health']=='up' for t in prom.get('data',{}).get('activeTargets',[])))
dashboard=urllib.request.build_opener(urllib.request.HTTPCookieProcessor(CookieJar()));c,d=http('/auth/login','POST',{'username':env.get('SENTINEL_USERNAME','sentinel'),'password':env['SENTINEL_PASSWORD']},form=True,opener=dashboard,urlbase='http://127.0.0.1:'+env.get('SENTINEL_PORT','8859'));record('sentinel-dashboard-authenticated',c==200 and isinstance(d,dict) and d.get('code',0)==0)
# Rate limit evidence is collected only on public query, not on reserved ticket-entry.
with concurrent.futures.ThreadPoolExecutor(12) as pool:codes=list(pool.map(lambda _:http('/api/showtimes')[0],range(30)))
record('sentinel-5qps-produces-real-429',429 in codes and any(code==200 for code in codes),{str(code):codes.count(code) for code in sorted(set(codes))})
health=[json.loads(l) for l in subprocess.check_output([docker,'ps','--filter','name=cinema-showcase-','--format','{{json .}}'],encoding='utf-8').splitlines()]
record('all-fourteen-services-healthy',len(health)==14 and all(x.get('HealthStatus')=='healthy' for x in health))
(out/'bundle-health.json').write_text(json.dumps(health,ensure_ascii=False,indent=2),encoding='utf-8')
(out/'bundle-transactions.json').write_text(json.dumps({'paid':paid['orderNo'],'refunded':refunded['orderNo'],'manualOperation':op,'statistics':stats},ensure_ascii=False,indent=2),encoding='utf-8')
print('TOTAL',len(results),'PASSED',sum(x['passed'] for x in results),flush=True)
