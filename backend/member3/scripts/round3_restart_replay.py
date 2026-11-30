"""Real MySQL operation replay across schedule JVM restart; requires the isolated round-three Mock setup."""
from round3_acceptance import req,ok,wait,movie,hall,create,initialize_open,body,docker,progress,order_state,ROOT
import uuid,json,datetime
from runtime import evidence_dir
if __name__=='__main__':
    report={'environment':'real MySQL durable local operations + unchanged HTTP MOCK; not formal order integration'}
    try:
        m=movie();h=hall();value=initialize_open(create(m,h));payload=body(m,h,5);operation=str(uuid.uuid4())
        headers={'X-Operation-Id':operation,'If-Match':str(value['version'])}
        first=ok(req(8081,f'/api/admin/showtimes/{value["id"]}','PUT',payload,headers));before=progress(operation);mock_before=order_state(value['id'])
        docker('restart','schedule');wait(lambda:req(8081,'/actuator/health/readiness')['http']==200)
        replay=ok(req(8081,f'/api/admin/showtimes/{value["id"]}','PUT',payload,headers));after=progress(operation)
        assert first==replay and before['status']==after['status']=='SUCCEEDED'
        assert before['phases']==after['phases'] and order_state(value['id'])==mock_before
        report.update(operationId=operation,first=first,replay=replay,before=before,after=after,mockEffectsUnchanged=True,status='PASS')
        ok(req(8081,f'/api/admin/showtimes/{value["id"]}/cancel','POST',headers={'X-Operation-Id':str(uuid.uuid4())}))
    except Exception as ex:report.update(status='FAIL',error=str(ex));raise
    finally:
        file=evidence_dir('round3')/f'restart-replay-{datetime.datetime.now():%H%M%S}.json';file.write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8');print(report['status'],file.name)
