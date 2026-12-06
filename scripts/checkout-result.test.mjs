import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
import assert from 'node:assert/strict';
import test from 'node:test';

const script = readFileSync(new URL('../src/main/resources/static/checkout.js', import.meta.url), 'utf8');
const id = '57aaf5a3-1e23-4e81-82ed-d056c4566800';
const active = 'checkout:v2:active';
const key = 'checkout:v2:' + id;
const orderUrl = '/api/orders/' + id;

function fixture() {
  const storage = new Map([[active, id], [key, JSON.stringify({token: 'fixture-token'})]]);
  const calls = [];
  let status = 'PENDING';
  let next = 'PAID';
  async function page(pathname = '/', search = '') {
    const elements = new Map();
    const el = name => {
      if (!elements.has(name)) elements.set(name, {
        hidden: name === 'result', classList: {toggle() {}},
        addEventListener(type, handler) { this['on' + type] = handler; }
      });
      return elements.get(name);
    };
    await runInNewContext(script, {
      URLSearchParams, history: {replaceState() {}}, window: {},
      location: {pathname, search, origin: 'http://localhost'},
      document: {getElementById: el},
      sessionStorage: {setItem: (k, v) => storage.set(k, v),
        getItem: k => storage.get(k) ?? null, removeItem: k => storage.delete(k)},
      fetch: async (path, options) => {
        calls.push([options.method ?? 'GET', path]);
        let body;
        if (path === orderUrl + '/payment/confirm') { status = next; body = {status}; }
        else if (path === orderUrl) body = {status};
        else if (path === '/api/products') body = [];
        else if (path === '/api/payment-config') body = {mode: 'disabled', enabled: false};
        else throw new Error(path);
        return {ok: true, json: async () => body};
      }
    });
    return el;
  }
  return {storage, calls, page, next(value) { next = value; }, status(value) { status = value; }};
}

const callback = '?orderId=' + id + '&paymentKey=fixture-key&amount=1000';
for (const [status, notice] of [['PAID', /완료/], ['FAILED', /승인하지/], ['CANCELLED', /취소/]]) {
  test(status + ': 새로고침은 GET으로 결과만 읽고, 상품 목록으로 나가면 복원하지 않는다', async () => {
    const f = fixture();
    f.next(status);
    let el = await f.page('/payment-success.html', callback);
    assert.match(el('notice').textContent, notice);
    assert.deepEqual(JSON.parse(f.storage.get(key)), {token: 'fixture-token', result: true});
    f.calls.length = 0;
    el = await f.page();
    assert.deepEqual(f.calls, [['GET', orderUrl]]);
    assert.equal(el('result').hidden, false);
    assert.match(el('notice').textContent, notice);
    el('home').onclick();
    f.calls.length = 0;
    el = await f.page();
    assert.equal(el('result').hidden, true);
    assert.deepEqual(f.calls, [['GET', '/api/products'], ['GET', '/api/payment-config']]);
  });
}

test('확인 중이면 동일 주문을 이어가고, 확정 상태를 조회하면 PG 키를 지운다', async () => {
  const f = fixture();
  f.next('CONFIRMING');
  await f.page('/payment-success.html', callback);
  assert.equal(JSON.parse(f.storage.get(key)).paymentKey, 'fixture-key');
  f.status('PAID');
  f.calls.length = 0;
  await f.page();
  assert.deepEqual(f.calls, [['GET', orderUrl]]);
  assert.equal(JSON.parse(f.storage.get(key)).paymentKey, undefined);
});
