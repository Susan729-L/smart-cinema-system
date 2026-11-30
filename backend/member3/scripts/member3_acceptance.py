"""Member3 final checks against an isolated real-MySQL + explicit HTTP Mock stack. Adds fixtures only."""
from round3_acceptance import req,ok,wait,movie,hall,create,initialize_open,fixture,st,progress,order_state,sql,DOCKER,ROOT
from runtime import port
from datetime import datetime,timedelta
from pathlib import Path
import argparse,concurrent.futures,json,subprocess,uuid,urllib.request

def run():
    report={'environment':'real MySQL and Compose; order effects are explicit in-memory MOCK, not formal integration','started':datetime.now().isoformat()}
    eligibility={}
    for scenario in ('NOT_OPEN','CANCELLING','CANCELLED','FINISHED','UNLISTED','CUTOFF'):
        m=movie();h=hall();value=initialize_open(create(m,h));id=value['id']
        if scenario=='NOT_OPEN':sql(f"UPDATE showtime SET sale_status='NOT_OPEN' WHERE id={id};")
        elif scenario=='UNLISTED':sql(f"UPDATE movie SET status='INACTIVE' WHERE id={m['id']};")
        elif scenario=='CUTOFF':sql(f"UPDATE showtime SET sale_cutoff=DATE_SUB(NOW(),INTERVAL 1 MINUTE) WHERE id={id};")
        else:sql(f"UPDATE showtime SET status='{scenario}',sale_status='CLOSED' WHERE id={id};")
        public=req(8081,f'/api/showtimes/{id}/seats');admin=req(8081,f'/api/admin/showtimes/{id}');internal=req(8081,f'/internal/showtimes/{id}')
        assert (public['http'],admin['http'],internal['http'])==(404,200,200)
        eligibility[scenario]={'publicSeats':404,'admin':200,'internal':200,'showtimeId':id,'tracePresent':bool(public['body'].get('traceId'))}
    report['eligibility']=eligibility
    report['operations']={'malformedGet':req(8081,'/internal/operations/bad!')['http'],'malformedRetry':req(8081,'/internal/operations/bad!/retry','POST')['http'],'missingGet':req(8081,'/internal/operations/missing-operation')['http'],'missingRetry':req(8081,'/internal/operations/missing-operation/retry','POST')['http']}
    assert list(report['operations'].values())==[400,400,404,404]
    m=movie();h=hall();value=create(m,h);fixture(value['id'],fail=100);op=str(uuid.uuid4());headers={'X-Operation-Id':op,'If-Match':str(value['version'])}
    assert req(8081,f'/api/admin/showtimes/{value["id"]}/cancel','POST',headers=headers)['http']==202
    assert st(value['id'])['status']=='CANCELLING'
    sql(f"UPDATE showtime SET start_time='{(datetime.now()-timedelta(minutes=1)).isoformat(sep=' ',timespec='seconds')}' WHERE id={value['id']};")
    fixture(value['id'],fail=0)
    with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:
        futures=[pool.submit(req,8081,f'/internal/operations/{op}/retry','POST'),pool.submit(req,8081,f'/api/admin/showtimes/{value["id"]}/cancel','POST',None,headers),pool.submit(req,8081,f'/api/admin/operations/{op}/retry','POST')]
        responses=[f.result() for f in futures]
    assert all(r['http']==200 for r in responses),responses
    wait(lambda:progress(op)['status']=='SUCCEEDED');effects=order_state(value['id']);assert effects['refundEffects']==effects['cancelEffects']==effects['voidEffects']==1
    for _ in range(2):ok(req(8081,f'/internal/operations/{op}/retry','POST'))
    assert order_state(value['id'])==effects
    report['pastStartConcurrentRetries']={'operationId':op,'responses':[r['http'] for r in responses],'progress':progress(op),'effects':effects}
    # Demonstrate real incoming trace across Nacos/LB and HTTP order calls; never record credentials.
    trace='trace-'+uuid.uuid4().hex;client=urllib.request.build_opener(urllib.request.ProxyHandler({}))
    with client.open(urllib.request.Request(f'http://127.0.0.1:{port(8082)}/demo/showtimes',headers={'X-Trace-Id':trace}),timeout=12) as response:assert response.status==200 and response.headers.get('X-Trace-Id')==trace
    m=movie();h=hall();value=create(m,h);op='trace-'+uuid.uuid4().hex
    ok(req(8081,f'/api/admin/showtimes/{value["id"]}/initialize','POST',{'operationId':op,'version':value['version']},{'X-Trace-Id':trace}))
    logs=subprocess.check_output(DOCKER+['logs','--no-color','--since','10m','schedule','consumer','mock-orders','coordinator-a','coordinator-b'],cwd=ROOT,text=True,encoding='utf-8',errors='replace')
    relevant=[line for line in logs.splitlines() if trace in line]
    assert any('consumer' in line for line in relevant) and any('schedule' in line for line in relevant) and any('mock_order_phase' in line for line in relevant)
    audit=ok(req(8090,'/demo/mock-orders/state'))['audit'];assert audit and all(row.get('traceId') and row['traceId']!='unassigned' for row in audit)
    report['trace']={'incomingConsumerScheduleOrderTrace':trace,'matchedLogLines':len(relevant),'coordinatorReconcileTraceSamples':[row['traceId'] for row in audit[-3:]],'sensitiveValuesRecorded':False}
    report['status']='PASS';return report

if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('--output',type=Path,required=True);args=parser.parse_args()
    if args.output.exists():parser.error('Choose a new output file; never overwrite historical evidence')
    report={'status':'FAIL'}
    try:report=run()
    except Exception as ex:report['error']=str(ex);raise
    finally:args.output.parent.mkdir(parents=True,exist_ok=True);args.output.write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8');print(report['status'])
