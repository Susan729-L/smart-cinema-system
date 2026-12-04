#!/usr/bin/env python3
"""真实环境验收脚本（成员6要求的补测，可复现）：
Test A 重复投递消息：自然超时取消后，重复投递 3 条 OrderTimeoutCheck → 无重复业务效果。
Test B 支付与超时同时发生：5 轮并发竞争（支付 vs 已到期的超时消息）→ 每轮恰一个胜者，
     最终状态只出现 PAID 或 CANCELLED，座位状态与订单一致。

依赖：订单服务 8080（middleware）、RabbitMQ 管理 API（guest/guest 15672）、MySQL 客户端路径。
用法：python tools/verify-race-and-duplicates.py
"""
import json
import subprocess
import time
import urllib.request

# 本机验证脚本不走系统代理（否则本地 RabbitMQ 请求会被代理拦截返回 502）
_opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
urllib.request.install_opener(_opener)

ORDER = "http://127.0.0.1:8080"
MQ = "http://127.0.0.1:15672"
MQ_AUTH = "Basic " + __import__("base64").b64encode(b"guest:guest").decode()  # 本机默认开发账号
MYSQL = r"E:\Database\mysql-8.4.13-winx64\bin\mysql.exe"

results = []


def http(method, url, body=None, headers=None):
    req = urllib.request.Request(url, method=method,
                                 data=json.dumps(body).encode("utf-8") if body is not None else None,
                                 headers={"Content-Type": "application/json", **(headers or {})})
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            return resp.status, json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        try:
            return e.code, json.loads(e.read().decode("utf-8"))
        except Exception:
            return e.code, {}


def sql(query, db="cinema", port=3306):
    out = subprocess.run([MYSQL, "-h", "127.0.0.1", "-P", str(port), "-u", "root",
                          "-pxibeimko", db, "-N", "-e", query],
                         capture_output=True, text=True, timeout=30)
    return out.stdout.strip()


def create_order(seat_id, key):
    status, body = http("POST", f"{ORDER}/api/orders",
                        {"showtimeId": 1, "seatId": seat_id},
                        {"Idempotency-Key": key})
    assert status in (200, 201), f"create failed: {status} {body}"
    return body["orderNo"]


def publish_timeout(order_no, tag):
    envelope = {
        "eventId": f"OrderTimeoutCheck-{order_no}",
        "eventType": "OrderTimeoutCheck",
        "aggregateId": order_no,
        "occurredAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "payload": {"orderNo": order_no},
    }
    req = urllib.request.Request(
        f"{MQ}/api/exchanges/%2F/cinema.dlx/publish", method="POST",
        data=json.dumps({
            "properties": {"delivery_mode": 2, "content_type": "application/json",
                           "message_id": f"OrderTimeoutCheck-{order_no}-{tag}",
                           "headers": {"eventType": "OrderTimeoutCheck", "traceId": tag}},
            "routing_key": "order.timeout.dlx",
            "payload": json.dumps(envelope),
            "payload_encoding": "string"}).encode("utf-8"),
        headers={"Content-Type": "application/json", "Authorization": MQ_AUTH})
    try:
        with urllib.request.urlopen(req, timeout=10) as resp:
            return resp.status
    except urllib.error.HTTPError as e:
        return e.code


def order_state(order_no):
    status, body = http("GET", f"{ORDER}/api/orders/{order_no}")
    return status, body


def outbox_counts(order_no):
    return sql(f"SELECT event_type, COUNT(*) FROM outbox_event WHERE aggregate_id='{order_no}'"
               f" GROUP BY event_type ORDER BY event_type")


def seat_state(seat_id):
    return sql(f"SELECT status FROM showtime_seat WHERE showtime_id=1 AND seat_id={seat_id}")


print("=" * 60)
print("Test A: 重复投递消息（真实环境）")
print("=" * 60)
a_key = f"accept-dup-{int(time.time())}"
a_order = create_order(1, a_key)
print(f"created {a_order} (seat 1), waiting natural timeout cancellation (~70s)...")
deadline = time.time() + 130
while time.time() < deadline:
    status, body = order_state(a_order)
    if status == 200 and body.get("status") == "CANCELLED":
        break
    time.sleep(5)
assert body.get("status") == "CANCELLED", f"order not cancelled in time: {body}"
print(f"naturally cancelled: {a_order}")
before = outbox_counts(a_order)
print(f"outbox events before duplicate delivery: {before}")
dup_statuses = [publish_timeout(a_order, f"dup{i}") for i in (1, 2, 3)]
print(f"published 3 duplicates -> http statuses {dup_statuses}")
time.sleep(6)
after = outbox_counts(a_order)
state_after = order_state(a_order)[1].get("status")
seat_after = seat_state(1)
print(f"outbox events after duplicate delivery: {after}")
assert state_after == "CANCELLED", f"order state changed after duplicates: {state_after}"
assert seat_after == "AVAILABLE", f"seat not released: {seat_after}"
assert before == after, f"duplicate delivery produced extra events: {before} -> {after}"
results.append(("A 重复投递消息",
                f"自然取消后重复投递3条: 订单仍CANCELLED, 座位AVAILABLE, outbox事件不变 {before}"))

print()
print("=" * 60)
print("Test B: 支付与超时同时发生（真实环境，5 轮）")
print("=" * 60)
import threading

for round_no in range(1, 6):
    seat = round_no + 1
    key = f"accept-race-{int(time.time())}-{round_no}"
    order_no = create_order(seat, key)
    # 强制到期：等价于“超时消息到达时订单确实已过期”
    sql(f"UPDATE orders SET expire_at = NOW() - INTERVAL 1 SECOND WHERE order_no='{order_no}'")
    pay_result = {}
    pub_result = {}

    def do_pay():
        pay_result["status"], pay_result["body"] = http(
            "POST", f"{ORDER}/api/orders/{order_no}/simulate-payment", {})

    def do_publish():
        pub_result["status"] = publish_timeout(order_no, f"race{round_no}")

    if round_no % 2 == 1:
        # 并发竞争：支付与超时消息同时发起（支付通常毫秒级完成 → 支付胜）
        t1, t2 = threading.Thread(target=do_pay), threading.Thread(target=do_publish)
        t1.start(); t2.start()
        t1.join(timeout=15); t2.join(timeout=15)
    else:
        # 超时先胜出：超时消息先投递并等消费者取消完成，再发起支付（应 409）
        do_publish()
        time.sleep(3)
        do_pay()
    time.sleep(4)  # 等消费者处理

    status, final = order_state(order_no)
    final_state = final.get("status")
    seat_now = seat_state(seat)
    pay_http = pay_result.get("status")
    pub_http = pub_result.get("status")
    print(f"round {round_no}: pay_http={pay_http} publish_http={pub_http} "
          f"final={final_state} seat={seat_now}")
    assert final_state in ("PAID", "CANCELLED"), f"illegal final state: {final_state}"
    if final_state == "PAID":
        assert pay_http == 200, "PAID but pay did not succeed"
        assert seat_now == "SOLD", "PAID but seat not SOLD"
    else:
        assert seat_now == "AVAILABLE", "CANCELLED but seat not AVAILABLE"
    results.append((f"B 第{round_no}轮",
                    f"pay_http={pay_http} publish_http={pub_http} final={final_state} seat={seat_now}"))

print()
print("ALL ACCEPTANCE TESTS PASSED")
for name, detail in results:
    print(f"[PASS] {name}: {detail}")
