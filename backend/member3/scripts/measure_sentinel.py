from runtime import port as mapped_port
"""Measure Sentinel responses for one schedule-service instance with Python stdlib."""
import argparse
import concurrent.futures
import json
import math
import collections
import socket
from urllib.parse import urlparse
import time
import urllib.error
import urllib.request


def one(url):
    started = time.perf_counter()
    try:
        with urllib.request.urlopen(url, timeout=5) as response:
            status = response.status
            response.read()
    except urllib.error.HTTPError as error:
        status = error.code
        error.read()
    except (TimeoutError, socket.timeout):
        status = "timeout"
    except urllib.error.URLError as error:
        status = "timeout" if isinstance(error.reason, (TimeoutError, socket.timeout)) else "connection"
    except Exception:
        status = "unexpected"
    return status, round((time.perf_counter() - started) * 1000, 2)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--url", default=f"http://127.0.0.1:{mapped_port(8081)}/api/showtimes")
    parser.add_argument("--count", type=int, default=20)
    parser.add_argument("--workers", type=int, default=20)
    parser.add_argument("--delay-ms", type=int, default=0)
    args = parser.parse_args()
    if not 1 <= args.count <= 100000 or not 1 <= args.workers <= 200 or args.delay_ms < 0:
        parser.error("count must be 1..100000; workers 1..200; delay-ms >= 0")
    if urlparse(args.url).scheme not in ("http", "https") or not urlparse(args.url).netloc:
        parser.error("url must be an absolute HTTP(S) URL")
    with concurrent.futures.ThreadPoolExecutor(max_workers=args.workers) as pool:
        futures = []
        for _ in range(args.count):
            futures.append(pool.submit(one, args.url))
            if args.delay_ms:
                time.sleep(args.delay_ms / 1000)
        results = [future.result() for future in futures]
    timings = sorted(latency for _, latency in results)
    print(json.dumps({
        "requests": len(results),
        "success": sum(status == 200 for status, _ in results),
        "limited": sum(status == 429 for status, _ in results),
        "other": sum(status not in (200, 429) for status, _ in results),
        "meanMs": round(sum(timings) / len(timings), 2),
        "maxMs": timings[-1],
        "p95Ms": timings[math.ceil(len(timings)*0.95)-1],
        "httpStatuses": dict(collections.Counter(str(status) for status,_ in results if isinstance(status,int))),
        "errors": dict(collections.Counter(status for status,_ in results if isinstance(status,str))),
    }, ensure_ascii=False))


if __name__ == "__main__":
    main()
