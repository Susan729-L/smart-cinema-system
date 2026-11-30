"""Run the real packaged application, exercise HTTP, then stop only that child process.
Usage: python scripts/smoke.py [--jar path] [--port 18081] [--java path]
Writes redacted evidence; does not save passwords or tokens in the result JSON.
"""
import argparse
import json
import os
from pathlib import Path
import subprocess
import time
import urllib.request
import urllib.error
from datetime import datetime, timezone, timedelta

ROOT = Path(__file__).resolve().parents[1]

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--jar', default=str(ROOT / 'auth-service/target/auth-service-1.2.0.jar'))
    parser.add_argument('--port', type=int, default=18081)
    parser.add_argument('--java', default='java')
    args = parser.parse_args()
    evidence = ROOT / 'evidence'
    evidence.mkdir(exist_ok=True)
    base = f'http://127.0.0.1:{args.port}'
    checks = []
    tokens = []

    def request(method, path, payload=None, token=None, expected=200):
        data = None if payload is None else json.dumps(payload).encode('utf-8')
        headers = {'Content-Type': 'application/json', 'X-Trace-Id': 'member2-real-http-smoke'}
        if token:
            headers['Authorization'] = 'Bearer ' + token
        req = urllib.request.Request(base + path, data=data, headers=headers, method=method)
        try:
            res = urllib.request.urlopen(req, timeout=5)
        except urllib.error.HTTPError as exc:
            res = exc
        with res:
            status = res.status
            body = json.loads(res.read().decode('utf-8'))
            assert status == expected, (method, path, status, expected)
            assert res.headers.get('X-Trace-Id') == 'member2-real-http-smoke'
        checks.append({'method': method, 'path': path, 'expected': expected, 'actual': status, 'traceHeader': 'PASS'})
        return body

    # Never connect to a pre-existing process and mistake it for this build.
    import socket
    with socket.socket() as sock:
        assert sock.connect_ex(('127.0.0.1', args.port)) != 0, 'Choose an unused smoke port'
    process = None
    with (evidence / 'runtime.log').open('w', encoding='utf-8') as log:
        try:
            process = subprocess.Popen([args.java, '-jar', args.jar, '--spring.profiles.active=dev',
                                        f'--server.port={args.port}'], cwd=ROOT, stdout=log, stderr=subprocess.STDOUT,
                                       creationflags=subprocess.CREATE_NO_WINDOW if os.name == 'nt' else 0)
            deadline = time.monotonic() + 60
            while True:
                if process.poll() is not None:
                    raise RuntimeError('Application exited; inspect evidence/runtime.log')
                try:
                    request('GET', '/actuator/health')
                    break
                except (urllib.error.URLError, TimeoutError):
                    if time.monotonic() >= deadline:
                        raise RuntimeError('Startup timeout')
                    time.sleep(0.3)
            request('GET', '/api/auth/me', expected=401)
            for username, role in [('viewer', 'USER'), ('admin', 'ADMIN'), ('checker01', 'CHECKER')]:
                login = request('POST', '/api/auth/login', {'username': username, 'password': 'CinemaDemo123!'})
                token = login['accessToken']
                tokens.append(token)
                assert login['user']['roles'] == [role]
                me = request('GET', '/api/auth/me', token=token)
                assert me['username'] == username and me['roles'] == [role]
                assert 'passwordHash' not in me
            request('POST', '/api/orders', {}, token=tokens[2], expected=403)
            request('POST', '/ticket-admin/api/login', {}, token=tokens[2], expected=403)
            request('POST', '/api/auth/login', {'username': 'viewer', 'password': 'WrongPass123!'}, expected=401)
            request('POST', '/api/auth/register', {'username': 'smokeuser', 'password': 'SmokePass123!'}, expected=201)
            request('POST', '/api/auth/register', {'username': 'smokeuser', 'password': 'SmokePass123!'}, expected=409)
            request('POST', '/api/auth/register', {'username': 'smokerole', 'password': 'SmokePass123!', 'role': 'ADMIN'}, expected=400)
            request('GET', '/api/auth/me', token='invalid.token.value', expected=401)
            request('GET', '/actuator/env', token=tokens[1], expected=403)
            request('POST', '/ticket-admin/api/checkin', {}, token=tokens[1], expected=403)
            request('POST', '/api/orders', {}, expected=401)
        finally:
            if process is not None:
                process.terminate()
                try:
                    process.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait(timeout=5)
    logs = (evidence / 'runtime.log').read_text(encoding='utf-8')
    for secret in [*tokens, 'CinemaDemo123!', 'WrongPass123!', 'SmokePass123!']:
        assert secret not in logs, 'Runtime logs contain sensitive content'
    result = {'timestamp': datetime.now(timezone(timedelta(hours=8))).isoformat(),
              'application': 'actual packaged auth-service JAR, dev H2', 'result': 'PASS',
              'checks': checks, 'sensitiveLogCheck': 'PASS',
              'limitations': 'No real order, MySQL, Redis, RabbitMQ, Shiro or cluster verification'}
    (evidence / 'http-smoke.json').write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding='utf-8')
    print(f'PASS: {len(checks)} actual HTTP checks; no credentials or tokens in runtime log')

if __name__ == '__main__':
    main()
