#!/usr/bin/env python3
"""开发用反向代理（仅本地联调）：8090 -> /api/auth/* 转发 auth-service 8081，其余转发 order-service 8080。
生产环境由 Nginx 承担该路由（成员6）；本脚本只用于本地复现成员2 ExternalBusinessTest 的单域名要求。
用法：python tools/dev-proxy.py [listen=8090] [auth=8081] [orders=8080]
"""
import http.server
import sys
import urllib.request
import urllib.error

LISTEN = int(sys.argv[1]) if len(sys.argv) > 1 else 8090
AUTH = f"http://127.0.0.1:{int(sys.argv[2]) if len(sys.argv) > 2 else 8081}"
ORDERS = f"http://127.0.0.1:{int(sys.argv[3]) if len(sys.argv) > 3 else 8080}"


class Proxy(http.server.BaseHTTPRequestHandler):
    def do(self, method):
        path = self.path
        target = AUTH if path.startswith("/api/auth/") else ORDERS
        url = target + path
        body = None
        length = int(self.headers.get("Content-Length") or 0)
        if length > 0:
            body = self.rfile.read(length)
        req = urllib.request.Request(url, data=body, method=method)
        for key in ("Content-Type", "Authorization", "Idempotency-Key", "X-Trace-Id", "Accept"):
            if key in self.headers:
                req.add_header(key, self.headers[key])
        try:
            with urllib.request.urlopen(req, timeout=60) as resp:
                data = resp.read()
                self.send_response(resp.status)
                for key, value in resp.headers.items():
                    if key.lower() in ("content-type", "x-trace-id"):
                        self.send_header(key, value)
                self.end_headers()
                self.wfile.write(data)
        except urllib.error.HTTPError as e:
            data = e.read()
            self.send_response(e.code)
            self.send_header("Content-Type", "application/json")
            self.end_headers()
            self.wfile.write(data)

    do_GET = lambda self: Proxy.do(self, "GET")
    do_POST = lambda self: Proxy.do(self, "POST")
    do_PUT = lambda self: Proxy.do(self, "PUT")
    do_DELETE = lambda self: Proxy.do(self, "DELETE")

    def log_message(self, fmt, *args):
        print(f"[proxy] {fmt % args}")


if __name__ == "__main__":
    print(f"dev proxy: :{LISTEN} -> auth {AUTH}, orders {ORDERS}")
    http.server.ThreadingHTTPServer(("127.0.0.1", LISTEN), Proxy).serve_forever()
