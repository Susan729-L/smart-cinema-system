"""Exercise real auth JAR bootstrap across restarts using persistent H2 (not MySQL/Shiro).
Secrets enter only child environment; evidence never includes raw credentials or tokens.
"""
import argparse
from datetime import datetime, timezone, timedelta
import json
import os
from pathlib import Path
import secrets
import socket
import subprocess
import time
import urllib.request
import urllib.error

ROOT = Path(__file__).resolve().parents[1]

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--java', default='java')
    parser.add_argument('--jar', default=str(ROOT / 'auth-service/target/auth-service-1.2.0.jar'))
    parser.add_argument('--port', type=int, default=18083)
    args = parser.parse_args()
    with socket.socket() as sock:
        assert sock.connect_ex(('127.0.0.1', args.port)) != 0, 'Choose an unused port'
    evidence = ROOT / 'evidence'
    evidence.mkdir(exist_ok=True)
    database = ROOT.parent / '.build-cache' / ('checker-smoke-' + secrets.token_hex(6))
    database.mkdir(parents=True, exist_ok=False)
    assert database.resolve().is_relative_to((ROOT.parent / '.build-cache').resolve())
    original = secrets.token_urlsafe(24)
    replacement = secrets.token_urlsafe(24)
    jwt_secret = secrets.token_urlsafe(48)
    checks = []
    hidden = [original, replacement, jwt_secret]
    base_env = os.environ.copy()
    base_env.update({'SPRING_PROFILES_ACTIVE': 'integration', 'DB_URL': 'jdbc:h2:file:' + (database/'cinema').as_posix(),
        'DB_USERNAME': 'sa', 'DB_PASSWORD': '', 'SPRING_SQL_INIT_MODE': 'always',
        'SPRING_SQL_INIT_SCHEMA_LOCATIONS': 'classpath:db/schema.sql',
        'JWT_SECRET': jwt_secret, 'CHECKER_USERNAME': 'shared_checker'})
    base = f'http://127.0.0.1:{args.port}'

    def request(path, body=None, expected=200):
        req = urllib.request.Request(base+path, data=None if body is None else json.dumps(body).encode(),
            headers={'Content-Type': 'application/json'}, method='GET' if body is None else 'POST')
        try: response = urllib.request.urlopen(req, timeout=3)
        except urllib.error.HTTPError as ex: response = ex
        with response:
            payload = json.loads(response.read())
            assert response.status == expected, f'{path} returned {response.status}, expected {expected}'
            return payload

    for phase, enabled, password, marker in [
            ('created', True, original, 'result=CREATED'),
            ('unchanged', True, replacement, 'result=EXISTS_UNCHANGED'),
            ('disabled', False, '', None)]:
        env = base_env | {'CHECKER_BOOTSTRAP_ENABLED': str(enabled).lower(), 'CHECKER_PASSWORD': password}
        log_path = evidence / f'checker-bootstrap-{phase}.log'
        with log_path.open('w', encoding='utf-8') as log:
            child = subprocess.Popen([args.java, '-jar', args.jar, f'--server.port={args.port}'],
                cwd=ROOT, env=env, stdout=log, stderr=subprocess.STDOUT,
                creationflags=subprocess.CREATE_NO_WINDOW if os.name=='nt' else 0)
            try:
                deadline = time.monotonic()+60
                while True:
                    assert child.poll() is None, 'Application exited; inspect bootstrap log'
                    text = log_path.read_text(encoding='utf-8')
                    if (marker and marker in text) or (not marker and 'Started AuthApplication' in text):
                        try:
                            request('/actuator/health')
                            break
                        except (urllib.error.URLError, TimeoutError): pass
                    if time.monotonic()>deadline: raise TimeoutError('Bootstrap startup timed out')
                    time.sleep(.25)
                login = request('/api/auth/login', {'username': 'shared_checker', 'password': original})
                hidden.append(login['accessToken'])
                assert login['user']['roles']==['CHECKER']
                checks.append({'phase':phase,'check':'existing original password authenticates as CHECKER','result':'PASS'})
                if phase=='created':
                    checks.append({'phase':phase,'check':'explicit bootstrap created account','result':'PASS'})
                elif phase=='unchanged':
                    request('/api/auth/login', {'username':'shared_checker','password':replacement}, expected=401)
                    checks.append({'phase':phase,'check':'bootstrap did not replace existing password','result':'PASS'})
                    checks.append({'phase':phase,'check':'restart reported EXISTS_UNCHANGED','result':'PASS'})
                else:
                    assert 'checker_bootstrap' not in log_path.read_text(encoding='utf-8')
                    checks.append({'phase':phase,'check':'bootstrap is disabled by configuration','result':'PASS'})
            finally:
                child.terminate()
                try:child.wait(timeout=10)
                except subprocess.TimeoutExpired:child.kill();child.wait(timeout=5)
        content=log_path.read_text(encoding='utf-8')
        assert all(secret not in content for secret in hidden),'Sensitive data appeared in log'
    result={'timestamp':datetime.now(timezone(timedelta(hours=8))).isoformat(),'result':'PASS','checks':checks,
        'application':'auth-service 1.2.0 actual JAR, non-dev profile, persistent H2 across 3 starts',
        'sensitiveLogCheck':'PASS','limitations':'Does not run MySQL, Shiro session HTTP, ES, RabbitMQ or frontend'}
    (evidence/'checker-bootstrap-smoke.json').write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf-8')
    print(f'PASS: {len(checks)} bootstrap checks across 3 real process starts; secrets absent from logs')

if __name__=='__main__':main()
