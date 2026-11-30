"""Run an already built Java module on the host, using Docker infrastructure. Does not print secrets."""
from runtime import ROOT,SOURCE_ROOT,settings,port
from pathlib import Path
import argparse,os,shutil,subprocess
if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('service',choices=['schedule','consumer','coordinator']);parser.add_argument('--discovery-ip');args=parser.parse_args()
    cfg=settings();env=os.environ.copy()
    required=['MYSQL_USER','MYSQL_PASSWORD']
    if args.service=='schedule' and any(not cfg.get(k) for k in required):parser.error('Create the private .env first')
    module={'schedule':'cinema-schedule-service','consumer':'cinema-consumer-demo','coordinator':'cinema-coordinator'}[args.service]
    jar=SOURCE_ROOT/module/'target'/f'{module}-0.1.0-SNAPSHOT.jar'
    if not jar.exists():parser.error('Build first: mvn '+('-f backend/pom.xml ' if SOURCE_ROOT!=ROOT else '')+'clean verify')
    java=str(Path(env['JAVA_HOME'])/'bin'/'java') if env.get('JAVA_HOME') else shutil.which('java')
    if not java:parser.error('Configure Java 17/JAVA_HOME')
    env.update(NACOS_SERVER_ADDR=f'127.0.0.1:{port(8848)}',SENTINEL_DASHBOARD=f'127.0.0.1:{port(8858)}',ZK_CONNECT=f'127.0.0.1:{port(2181)}')
    if args.service=='schedule':
        if not args.discovery_ip:parser.error('--discovery-ip must be a host address reachable from the container consumer; see development-guide.md')
        env.update(SCHEDULE_PORT=str(port(8081)),SCHEDULE_INSTANCE_ID='local-ide-demo',NACOS_DISCOVERY_IP=args.discovery_ip,NACOS_DISCOVERY_PORT=str(port(8081)),SENTINEL_CLIENT_IP=args.discovery_ip,DB_URL=f'jdbc:mysql://127.0.0.1:{port(3306)}/cinema_schedule?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai',DB_USER=cfg['MYSQL_USER'],DB_PASSWORD=cfg['MYSQL_PASSWORD'],CINEMA_ADMIN_DEVELOPMENT_ENABLED='true')
    elif args.service=='consumer':env['CONSUMER_PORT']=str(port(8082))
    else:env.update(COORDINATOR_PORT=str(port(8083)),COORDINATOR_INSTANCE_ID='local-debug',RECONCILE_DRY_RUN='true')
    result=subprocess.run([java,'-Xms128m','-Xmx384m','-jar',str(jar)],cwd=ROOT,env=env)
    raise SystemExit(result.returncode)
