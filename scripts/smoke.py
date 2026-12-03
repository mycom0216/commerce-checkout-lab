#!/usr/bin/env python3
"""Exercise the running checkout API with the Python standard library."""
import argparse
import json
import time
import uuid
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen


def api(base, path, method="GET", body=None, key=None):
    headers = {"Accept": "application/json"}
    if body is not None:
        headers["Content-Type"] = "application/json"
    if key:
        headers["Idempotency-Key"] = key
    request = Request(
        base + path, None if body is None else json.dumps(body).encode("utf-8"),
        headers, method=method,
    )
    try:
        response = urlopen(request, timeout=5)
    except HTTPError as error:
        response = error
    with response:
        return response.status, json.load(response)


def expect(result, status):
    actual, body = result
    if actual != status:
        raise AssertionError(f"Expected HTTP {status}, got {actual}: {body}")
    return body


def check(condition, message):
    if not condition:
        raise AssertionError(message)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", default="http://127.0.0.1:8080")
    parser.add_argument("--wait", type=float, default=30)
    args = parser.parse_args()
    base = args.base.rstrip("/")
    deadline = time.monotonic() + args.wait
    while True:
        try:
            products = expect(api(base, "/api/products"), 200)
            break
        except (URLError, TimeoutError) as error:
            if time.monotonic() >= deadline:
                raise RuntimeError("The local checkout API did not become ready") from error
            time.sleep(0.5)
    product = next(entry for entry in products if entry["id"] == "P100")
    order = expect(api(base, "/api/orders", "POST",
                       {"items": [{"productId": product["id"], "quantity": 2}]}), 201)
    amount = product["price"] * 2
    check(order["status"] == "PENDING" and order["totalAmount"] == amount,
          f"Incorrect order state/total: {order}")
    print(f"201 order PENDING, total KRW {amount}")
    path = f'/api/orders/{order["id"]}'
    payments = path + "/payments"
    prefix = f"smoke-{uuid.uuid4().hex}"
    rejected = expect(api(base, payments, "POST", {"amount": amount, "outcome": "DECLINE"},
                          prefix + "-decline"), 200)
    check(rejected["status"] == "DECLINED" and rejected["orderStatus"] == "PENDING",
          f"Decline changed order: {rejected}")
    print("200 simulated decline, order still PENDING")
    approval = {"amount": amount, "outcome": "APPROVE"}
    paid = expect(api(base, payments, "POST", approval, prefix + "-approve"), 200)
    check(paid["status"] == "APPROVED" and paid["orderStatus"] == "PAID", f"Not approved: {paid}")
    replay = expect(api(base, payments, "POST", approval, prefix + "-approve"), 200)
    check(replay == paid, f"Replay changed response: {replay}")
    expect(api(base, payments, "POST", approval, prefix + "-second"), 409)
    fetched = expect(api(base, path), 200)
    check(fetched["status"] == "PAID", f"Expected PAID state: {fetched}")
    print("200 approved; exact replay matched; new key rejected with 409; lookup remains PAID")


if __name__ == "__main__":
    main()
