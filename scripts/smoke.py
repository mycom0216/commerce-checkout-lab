#!/usr/bin/env python3
"""Smoke test the packaged server. No provider or credentials needed."""
import json
import time
import urllib.error
import urllib.request

BASE = 'http://127.0.0.1:8080'


def call(path, payload=None, headers=None):
    headers = dict(headers or {})
    data = None
    if payload is not None:
        headers['Content-Type'] = 'application/json'
        data = json.dumps(payload).encode()
    req = urllib.request.Request(BASE + path, data, headers)
    try:
        res = urllib.request.urlopen(req, timeout=3)
    except urllib.error.HTTPError as err:
        res = err
    with res:
        data = res.read().decode()
        return res.status, json.loads(data) if 'application/json' in res.headers.get('Content-Type', '') else data


for _ in range(60):
    try:
        if call('/actuator/health')[0] == 200:
            break
    except (urllib.error.URLError, TimeoutError):
        pass
    time.sleep(0.5)
else:
    raise RuntimeError('Server never became healthy')

assert call('/')[0] == 200
assert call('/payment-success.html')[0] == 200
assert call('/api/payment-config')[1]['enabled'] is False
assert len(call('/api/products')[1]) == 3
status, result = call('/api/orders', {'items': [{'productId': 'P100', 'quantity': 2}]})
assert status == 201 and result['order']['totalAmount'] == 24000
url = '/api/orders/' + result['order']['id']
assert call(url)[0] == 404
headers = {'X-Checkout-Token': result['checkoutToken']}
assert call(url, headers=headers)[1]['status'] == 'PENDING'
assert call(url + '/payment/confirm', {'amount': 24000, 'paymentKey': 'disabled-local'}, headers)[0] == 503
print('Packaged checkout, token auth, and fail-closed PG mode passed')
