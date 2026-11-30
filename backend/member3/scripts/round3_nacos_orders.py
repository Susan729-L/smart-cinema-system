"""Prove the real Nacos route using the isolated HTTP order simulator; restore registration/config on exit."""
from round3_acceptance import ROOT,DOCKER,req,ok,wait,movie,hall,create,initialize_open
import subprocess,urllib.request,urllib.parse,urllib.error,json,uuid,datetime,threading
from runtime import port as mapped_port, evidence_dir
EXTRA=['-f','compose.round3-nacos-mock.yml']
BASE=DOCKER[:DOCKER.index('--profile')]
TAIL=DOCKER[DOCKER.index('--profile'):]
def compose(extra):
    subprocess.run(BASE+extra+TAIL+['up','-d','--no-build','schedule'],cwd=ROOT,check=True,stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
def nacos(method,params,path='/nacos/v1/ns/instance'):
    url=f'http://127.0.0.1:{mapped_port(8848)}'+path+'?'+urllib.parse.urlencode(params)
    request=urllib.request.Request(url,method=method)
    opener=urllib.request.build_opener(urllib.request.ProxyHandler({}))
    try:
        with opener.open(request,timeout=12) as response:return response.read().decode()
    except urllib.error.HTTPError as ex:raise RuntimeError(str(ex.code)+': '+ex.read().decode()[:1500])
if __name__=='__main__':
    container=subprocess.check_output(DOCKER+['ps','-q','mock-orders'],cwd=ROOT,text=True).strip()
    ip=subprocess.check_output(['docker','inspect','-f','{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}',container],text=True).strip()
    params={'serviceName':'cinema-order-service','ip':ip,'port':8090,'ephemeral':'true'}
    stop=threading.Event();heartbeats=[];beat_thread=None
    def heartbeat():
        while not stop.wait(3):
            try:heartbeats.append(nacos('PUT',{'serviceName':'cinema-order-service','beat':json.dumps({'serviceName':'cinema-order-service','ip':ip,'port':8090,'cluster':'DEFAULT','ephemeral':True})},'/nacos/v1/ns/instance/beat'))
            except Exception as ex:heartbeats.append(str(ex))
    report={'environment':'real Nacos discovery -> HTTP MOCK order simulator; not formal order integration','serviceName':'cinema-order-service','mockIp':ip}
    try:
        before=req(8848,'/nacos/v1/ns/instance/list?serviceName=cinema-order-service')
        assert before['http']==400 or (before['http']==200 and not before['body'].get('hosts')), 'Refuse to mix test registration with existing order instances'
        report['registration']=nacos('POST',params);assert report['registration']=='ok'
        beat_thread=threading.Thread(target=heartbeat,daemon=True);beat_thread.start()
        report['instances']=json.loads(nacos('GET',{'serviceName':'cinema-order-service','healthyOnly':'true'},'/nacos/v1/ns/instance/list'))
        compose(EXTRA);wait(lambda:req(8081,'/actuator/health/readiness')['http']==200)
        m=movie();h=hall();st=create(m,h);opened=initialize_open(st)
        assert opened['initializationMode']=='MOCK' and opened['saleStatus']=='OPEN'
        cancelled=ok(req(8081,f'/api/admin/showtimes/{st["id"]}/cancel','POST',headers={'X-Operation-Id':str(uuid.uuid4())}))
        assert cancelled['status']=='CANCELLED';report['opened']=opened;report['cancelled']=cancelled;report['status']='PASS'
    except Exception as ex:report['status']='FAIL';report['error']=str(ex);raise
    finally:
        stop.set()
        if beat_thread is not None:beat_thread.join(13)
        report['heartbeatCount']=len(heartbeats)
        try:compose([])
        finally:
            try:report['deregistration']=nacos('DELETE',params)
            except Exception as cleanup:report['cleanupError']=str(cleanup)
        target=evidence_dir('round3')/f'nacos-orders-{datetime.datetime.now():%H%M%S}.json';target.write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8');print(report['status'],target.name)
