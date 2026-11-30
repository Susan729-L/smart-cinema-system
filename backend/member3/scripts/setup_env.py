"""Create a private per-machine .env; never overwrite an existing file or print passwords."""
from runtime import ROOT
import argparse,re,secrets
if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('--project-name',default='smart-cinema-system');parser.add_argument('--port-offset',type=int,default=0);args=parser.parse_args()
    if not re.fullmatch('[a-z0-9][a-z0-9_-]{0,62}',args.project_name) or not 0<=args.port_offset<=40000:parser.error('invalid project name or port offset')
    target=ROOT/'.env'
    if target.exists():print('Using existing private .env; no changes made');raise SystemExit(0)
    values={'MYSQL_ROOT_PASSWORD':secrets.token_urlsafe(24),'MYSQL_PASSWORD':secrets.token_urlsafe(24),'SENTINEL_PASSWORD':secrets.token_urlsafe(24),'COMPOSE_PROJECT_NAME':args.project_name,'CINEMA_PORT_OFFSET':str(args.port_offset)}
    values['DB_PASSWORD']=values['MYSQL_PASSWORD']
    for key,base in {'MYSQL_PORT':3306,'NACOS_PORT':8848,'NACOS_GRPC_PORT':9848,'ZK_PORT':2181,'SENTINEL_PORT':8858,'SCHEDULE_HTTP_PORT':8081,'CONSUMER_HTTP_PORT':8082,'COORDINATOR_A_HTTP_PORT':8083,'COORDINATOR_B_HTTP_PORT':8084,'SCHEDULE_B_HTTP_PORT':8085,'MOCK_ORDER_HTTP_PORT':8090}.items():values[key]=str(base+args.port_offset)
    lines=[]
    for line in (ROOT/'.env.example').read_text(encoding='utf-8').splitlines():
        key=line.split('=',1)[0]
        lines.append(f'{key}={values[key]}' if key in values else line)
    with target.open('x',encoding='utf-8',newline='\n') as stream:stream.write('\n'.join(lines)+'\n')
    print('Created ignored .env with fresh local passwords; project='+args.project_name)
