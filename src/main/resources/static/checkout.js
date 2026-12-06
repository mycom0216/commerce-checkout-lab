'use strict';

const $ = id => document.getElementById(id);
const lookupKey = id => 'checkout:v2:' + id;
const activeKey = 'checkout:v2:active';
const finalStatuses = new Set(['PAID', 'FAILED', 'CANCELLED']);
const won = value => new Intl.NumberFormat('ko-KR').format(value) + '원';
const statuses = {
  PENDING: '아직 승인된 결제가 없어요.',
  CONFIRMING: '승인 결과를 확인 중이에요. 새로 결제하지 말고 같은 주문으로 다시 확인해 주세요.',
  PAID: '결제가 완료됐어요.',
  FAILED: 'PG에서 결제를 승인하지 않았어요.',
  CANCELLING: '취소 결과를 확인 중이에요.',
  CANCELLED: '결제가 전액 취소됐어요.',
  REVIEW: '운영자의 결제 확인이 필요해요. 다시 결제하지 마세요.'
};

// 주문 조회 권한은 URL이 아닌 헤더로 보낸다. 응답 본문은 성공·실패 모두 JSON 계약을 사용한다.
async function api(path, options = {}) {
  const {token, data, ...rest} = options;
  const response = await fetch(path, {
    ...rest,
    headers: {...(token && {'X-Checkout-Token': token}), ...(data && {'Content-Type': 'application/json'})},
    ...(data && {body: JSON.stringify(data)})
  });
  const result = await response.json();
  if (!response.ok) throw new Error(result.message || '일시적으로 요청을 처리할 수 없어요.');
  return result;
}
function show(status, id) {
  $('notice').textContent = statuses[status] || '결제 상태를 확인해 주세요.';
  $('reference').textContent = id ? '주문번호: ' + id : '';
  $('resume').hidden = !['CONFIRMING','CANCELLING','REVIEW'].includes(status);
  $('home').hidden = !$('resume').hidden;
}
function resultView() { $('catalog').hidden = true; $('result').hidden = false; }
function save(id, value) { sessionStorage.setItem(lookupKey(id), JSON.stringify(value)); }
function saved(id) { return JSON.parse(sessionStorage.getItem(lookupKey(id)) || 'null'); }

// 새로 주문하지 않고 서버의 저장 상태부터 읽는다. 인증 키가 있고 아직 진행 중일 때만 기존 주문 승인을 이어간다.
async function restore(id, payment) {
  resultView();
  $('resume').disabled = true;
  try {
    const order = await api('/api/orders/' + id, {token: payment.token});
    if (['PENDING','CONFIRMING'].includes(order.status) && payment.paymentKey) {
      const reply = await api('/api/orders/' + id + '/payment/confirm', {
        method: 'POST', token: payment.token, data: {paymentKey: payment.paymentKey, amount: payment.amount}
      });
      show(reply.status, id);
      if (finalStatuses.has(reply.status)) save(id, {token: payment.token, result: true});
    } else {
      show(order.status, id);
      // 확정된 주문의 PG 키는 버린다. 결과 화면은 상품 목록으로 나갈 때까지 GET으로만 복원한다.
      if (finalStatuses.has(order.status)) save(id, {token: payment.token, result: true});
    }
  } catch (e) {
    $('notice').textContent = '승인을 확인하지 못했어요. 새로 결제하지 말고 같은 주문으로 다시 확인해 주세요. ' + e.message;
    $('reference').textContent = '주문번호: ' + id;
    $('resume').hidden = false;
  } finally { $('resume').disabled = false; }
}

function openResult(id) {
  // 다시 확인할 때도 마지막으로 저장된 상태를 읽어, 이미 버린 승인 키를 재사용하지 않는다.
  $('resume').onclick = () => restore(id, saved(id));
  return restore(id, saved(id));
}

async function start() {
  $('home').addEventListener('click', () => sessionStorage.removeItem(activeKey));
  // 콜백 쿼리를 먼저 복사한 다음 주소창을 정리한다. 성공 경로도 결제가 승인됐다는 뜻은 아니다.
  const params = new URLSearchParams(location.search);
  const route = location.pathname;
  if (['/payment-success.html','/payment-fail.html'].includes(route)) {
    resultView();
    // The sensitive PG callback value is never included in analytics or copied to the UI.
    history.replaceState(null, '', '/');
    const id = params.get('orderId') || sessionStorage.getItem(activeKey);
    const existing = id && /^[a-f0-9-]{36}$/.test(id) ? saved(id) : null;
    if (route === '/payment-fail.html' && !existing?.paymentKey) {
      sessionStorage.removeItem(activeKey);
      $('home').hidden = false;
      $('notice').textContent = '결제 인증이 완료되지 않았어요. 결제 내역이 의심되면 새로 결제하기 전에 확인해 주세요.';
      if (id && existing) $('reference').textContent = '주문번호: ' + id;
      return;
    }
    if (!existing || (route === '/payment-success.html' && !params.get('paymentKey'))) {
      $('reference').textContent = id ? '주문번호: ' + id : '';
      $('notice').textContent = '이 탭에서 주문을 확인할 수 없어요. 다시 결제하기 전에 상태를 확인해 주세요.';
      return;
    }
    const payment = route === '/payment-success.html' ? {
      ...existing, paymentKey: params.get('paymentKey'), amount: Number(params.get('amount'))
    } : existing;
    save(id, payment);
    sessionStorage.setItem(activeKey, id);
    return openResult(id);
  }
  const activeId = sessionStorage.getItem(activeKey);
  const active = activeId && saved(activeId);
  if (active?.paymentKey || active?.result) return openResult(activeId);

  // 상품 목록과 PG 설정은 서로 의존하지 않는다. 두 요청을 동시에 시작해 대기를 줄인다.
  const [products, config] = await Promise.all([api('/api/products'), api('/api/payment-config')]);
  $('mode').textContent = config.mode === 'live' ? '운영 결제 · 실제로 청구됩니다' :
    config.mode === 'test' ? 'PG 테스트 · 청구되지 않습니다' : '결제 비활성화 · 운영 키가 설정되지 않았습니다';
  $('mode').classList.toggle('live', config.mode === 'live');
  if (config.enabled && config.baseUrl !== location.origin) {
    const link = document.createElement('a');
    link.href = config.baseUrl;
    link.textContent = '설정된 결제 주소에서 열기';
    $('notice').append(link);
  }
  const entries = products.map(product => {
    const label = document.createElement('label');
    label.className = 'item';
    const name = document.createElement('strong');
    name.textContent = product.name;
    const price = document.createElement('span');
    price.textContent = won(product.price);
    price.className = 'price';
    name.append(price);
    const field = document.createElement('input');
    Object.assign(field, {type: 'number', min: 0, max: 100, value: '0', step: 1, required: true});
    field.setAttribute('aria-label', product.name + ' 수량');
    label.append(name, field);
    $('products').append(label);
    return {product, field};
  });
  const ready = () => config.enabled && config.baseUrl === location.origin && typeof window.TossPayments === 'function';
  // 이 값은 화면에서만 쓰는 예상 합계다. 실제 주문 금액은 상품 ID와 수량을 받은 서버가 계산한다.
  function sum() {
    const amount = entries.reduce((n, {product, field}) => n + product.price * (Number(field.value) || 0), 0);
    $('total').textContent = won(amount);
    $('pay').disabled = !ready() || amount <= 0;
  }
  $('checkout-form').addEventListener('input', sum);
  if (config.enabled && config.baseUrl === location.origin && typeof window.TossPayments !== 'function')
    $('notice').textContent = '토스페이먼츠 결제창을 불러오지 못했어요. 연결 상태를 확인하고 새로고침해 주세요.';
  $('checkout-form').addEventListener('submit', async event => {
    event.preventDefault();
    if (!ready()) return;
    $('pay').disabled = true;
    entries.forEach(({field}) => field.disabled = true);
    $('notice').textContent = '주문 금액을 확인하는 중이에요.';
    try {
      const items = entries.map(({product, field}) => ({productId: product.id, quantity: Number(field.value)}))
        .filter(item => item.quantity > 0);
      // 같은 탭에서 결제창 왕복 후 주문을 찾도록, 발급 토큰을 탭 범위의 sessionStorage에 보관한다.
      const created = await api('/api/orders', {method: 'POST', data: {items}});
      const order = created.order;
      save(order.id, {token: created.checkoutToken});
      sessionStorage.setItem(activeKey, order.id);
      const tossPayments = window.TossPayments(config.clientKey);
      const payment = tossPayments.payment({customerKey: window.TossPayments.ANONYMOUS});
      $('catalog').hidden = true;
      $('review').hidden = false;
      $('order-total').textContent = won(order.totalAmount);
      $('notice').textContent = '';
      // The SDK starts on a new direct user gesture, not after waiting for order creation.
      $('open-pg').onclick = async () => {
        $('open-pg').disabled = true;
        $('notice').textContent = '결제창을 여는 중이에요.';
        try {
          await payment.requestPayment({
            method: 'CARD',
            amount: {currency: 'KRW', value: order.totalAmount},
            orderId: order.id,
            orderName: '상품 주문 ' + order.id.slice(0, 8),
            successUrl: config.baseUrl + '/payment-success.html',
            failUrl: config.baseUrl + '/payment-fail.html',
            card: {flowMode: 'DEFAULT', useEscrow: false}
          });
        } catch {
          $('notice').textContent = '결제창이 열리지 않았거나 결제 인증이 중단됐어요.';
        } finally { $('open-pg').disabled = false; }
      };
    } catch {
      $('notice').textContent = '주문을 준비하지 못했어요. 잠시 후 다시 시도해 주세요.';
    } finally {
      entries.forEach(({field}) => field.disabled = false);
      sum();
    }
  });
  sum();
}
start().catch(() => { $('notice').textContent = '주문 정보를 불러오지 못했어요. 잠시 후 새로고침해 주세요.'; });
