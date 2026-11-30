"""Run the real packaged checkin-service JAR, exercise HTTP, then stop only that child.

Usage: python scripts/smoke.py [--jar path] [--port 18085] [--mgmt-port 18086] [--java path]
Writes redacted evidence; never saves passwords, cookies or tokens to the result JSON.
"""
import argparse
import json
import os
from pathlib import Path
import socket
import subprocess
import time
import urllib.request
import urllib.error
from datetime import datetime, timezone, timedelta

ROOT = Path(__file__).resolve().parents[1]

def request(base, method, path, payload=None, cookie=None, expected=200, trace='member5-real-http-smoke', check_trace=True):
    data = None if payload is None else json.dumps(payload).encode('utf-8')
    headers = {'Content-Type': 'application/json', 'X-Trace-Id': trace}
    if cookie:
        headers['Cookie'] = cookie
    req = urllib.request.Request(base + path, data=data, headers=headers, method=method)
    try:
        res = urllib.request.urlopen(req, timeout=5)
    except urllib.error.HTTPError as exc:
        res = exc
    with res:
        status = res.status
        raw = res.read().decode('utf-8', errors='replace')
        # 管理端口是独立 Servlet context，不经过主应用 TraceFilter，因此不回显 trace 头
        if check_trace:
            assert res.headers.get('X-Trace-Id') == trace, 'Trace header not echoed'
        assert status == expected, (method, path, status, expected)
        try:
            body = json.loads(raw) if raw else {}
        except json.JSONDecodeError:
            # 健康端点等可能返回非 JSON 文本；此处仅关心状态码
            body = {}
    return body

def wait_until(base, process, deadline):
    while True:
        if process.poll() is not None:
            raise RuntimeError('Application exited; inspect evidence/runtime.log')
        try:
            request(base, 'GET', '/actuator/health', check_trace=False)
            return
        except (urllib.error.URLError, TimeoutError, AssertionError):
            if time.monotonic() >= deadline:
                raise RuntimeError('Startup timeout')
            time.sleep(0.3)

def port_free(port):
    with socket.socket() as s:
        return s.connect_ex(('127.0.0.1', port)) != 0

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--jar', default=str(ROOT / 'checkin-service/target/checkin-service-1.0.0.jar'))
    parser.add_argument('--port', type=int, default=18085)
    parser.add_argument('--mgmt-port', type=int, default=18086)
    parser.add_argument('--java', default='java')
    args = parser.parse_args()
    evidence = ROOT / 'evidence'
    evidence.mkdir(exist_ok=True)
    base = f'http://127.0.0.1:{args.port}'
    mgmt = f'http://127.0.0.1:{args.mgmt_port}'
    checks = []

    assert port_free(args.port), 'Choose an unused smoke port'
    assert port_free(args.mgmt_port), 'Choose an unused management port'

    process = None
    with (evidence / 'runtime.log').open('w', encoding='utf-8') as log:
        try:
            process = subprocess.Popen(
                [args.java, '-jar', args.jar, '--spring.profiles.active=dev',
                 f'--server.port={args.port}', f'--management.server.port={args.mgmt_port}'],
                cwd=ROOT, stdout=log, stderr=subprocess.STDOUT,
                creationflags=subprocess.CREATE_NO_WINDOW if os.name == 'nt' else 0)
            # actuator 暴露在独立管理端口；启动探测与 health 检查都用 mgmt
            wait_until(mgmt, process, time.monotonic() + 60)

            request(mgmt, 'GET', '/actuator/health', check_trace=False)
            checks.append({'check': 'health', 'status': 'PASS'})

            # Shiro 登录：响应体不保存密码；Cookie 只存在于内存
            req = urllib.request.Request(base + '/ticket-admin/api/login',
                                         data=b'username=checker01&password=CinemaDemo123!',
                                         headers={'Content-Type': 'application/x-www-form-urlencoded',
                                                  'X-Trace-Id': 'member5-real-http-smoke'},
                                         method='POST')
            with urllib.request.urlopen(req, timeout=5) as res:
                login = json.loads(res.read().decode('utf-8'))
                cookie = res.headers.get('Set-Cookie', '').split(';')[0]
                assert res.headers.get('X-Trace-Id') == 'member5-real-http-smoke'
            assert login['authenticated'] is True and 'CHECKER' in login['roles']
            checks.append({'check': 'shiro_login', 'status': 'PASS'})

            first = request(base, 'POST', '/ticket-admin/api/checkin',
                            {'ticketCode': 'TKT-DEMO-0001', 'showtimeId': 9}, cookie=cookie)
            assert first['status'] == 'SUCCESS' and first['checkinNo']
            checks.append({'check': 'checkin_success', 'status': 'PASS'})

            second = request(base, 'POST', '/ticket-admin/api/checkin',
                             {'ticketCode': 'TKT-DEMO-0001', 'showtimeId': 9}, cookie=cookie)
            assert second['status'] == 'ALREADY_CHECKED_IN'
            checks.append({'check': 'duplicate_checkin', 'status': 'PASS'})

            hits = request(base, 'GET', '/ticket-admin/api/search?keyword=TKT-DEMO-0001&checkedIn=true', cookie=cookie)
            assert hits['total'] >= 0 and hits['indexMayLag'] is True
            checks.append({'check': 'search', 'status': 'PASS'})

            with urllib.request.urlopen(mgmt + '/actuator/prometheus', timeout=5) as res:
                metrics = res.read().decode('utf-8')
            assert 'cinema_checkin_total' in metrics and 'cinema_checkin_inflight' in metrics
            checks.append({'check': 'prometheus', 'status': 'PASS'})
        finally:
            if process is not None:
                process.terminate()
                try:
                    process.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait(timeout=5)

    logs = (evidence / 'runtime.log').read_text(encoding='utf-8')
    for secret in ['CinemaDemo123!', cookie if 'cookie' in locals() else '__none__']:
        assert secret not in logs, 'Runtime logs contain sensitive content'
    result = {
        'timestamp': datetime.now(timezone(timedelta(hours=8))).isoformat(),
        'application': 'actual packaged checkin-service JAR, dev H2 profile',
        'result': 'PASS',
        'checks': checks,
        'sensitiveLogCheck': 'PASS',
        'limitations': 'Dev H2 demo only; no real MySQL/ES/RabbitMQ, no cluster or load-test verification'
    }
    (evidence / 'http-smoke.json').write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding='utf-8')
    print(f'PASS: {len(checks)} actual HTTP checks; no credentials in runtime log')

if __name__ == '__main__':
    main()
