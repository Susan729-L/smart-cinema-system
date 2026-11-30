"""Read-only smoke checks for the real local Compose stack; no business fixtures created."""
import argparse,json,time,urllib.request,urllib.error
from pathlib import Path
from runtime import port
from sanitize_evidence import sanitize

def check():
    client=urllib.request.build_opener(urllib.request.ProxyHandler({}));result={}
    for service,number in [('schedule',8081),('consumer',8082),('coordinator-a',8083),('coordinator-b',8084)]:
        with client.open(f'http://127.0.0.1:{port(number)}/actuator/health/readiness',timeout=12) as r:
            body=json.load(r);assert r.status==200 and body['status']=='UP';result[service]=body
    calls={}
    for number,path in [(8081,'/api/movies'),(8081,'/api/cinemas'),(8081,'/api/showtimes'),(8082,'/demo/instances'),(8082,'/demo/showtimes'),(8083,'/internal/coordinator/status'),(8084,'/internal/coordinator/status')]:
        with client.open(f'http://127.0.0.1:{port(number)}{path}',timeout=12) as r:
            calls[f'{number}{path}']={'http':r.status,'body':json.load(r),'instanceHeader':r.headers.get('X-Schedule-Instance')}
    assert sum(calls[f'{p}/internal/coordinator/status']['body']['role']=='LEADER' for p in [8083,8084])==1
    assert calls['8082/demo/showtimes']['instanceHeader']=='schedule-a'
    return {'readiness':result,'calls':calls}

if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('--output',type=Path,required=True);a=parser.parse_args()
    if a.output.exists():parser.error('Evidence already exists; choose a new filename')
    report={'environment':'real Docker Compose MySQL/Nacos/Sentinel/ZooKeeper','started':time.strftime('%Y-%m-%d %H:%M:%S')}
    try:report['result']=check();report['status']='PASS'
    except Exception as ex:report['status']='FAIL';report['error']=str(ex)
    a.output.parent.mkdir(parents=True,exist_ok=True);a.output.write_text(sanitize(json.dumps(report,indent=2)),encoding='utf-8');print(report['status']);raise SystemExit(report['status']!='PASS')
