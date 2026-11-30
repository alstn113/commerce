'use strict';
// commerce 빠른 시험 화면. 빌드가 없고, 요청은 모두 같은 출처(gateway)로 가며, JWT는 이 페이지 메모리에만 둔다.

const PASSWORD = 'demo-pass-1234';
// 왜: admin 비밀번호는 user 서비스의 local 설정 값과 같아야 한다(시드의 DEMO_ADMIN_PASSWORD 기본값도 같은 값).
const ACCOUNTS = {
  A: { email: 'demo-a@commerce.local', password: PASSWORD },
  B: { email: 'demo-b@commerce.local', password: PASSWORD },
  C: { email: 'demo-c@commerce.local', password: PASSWORD },
  admin: { email: 'admin@commerce.local', password: 'local-admin-1234' },
};
const PROBES = {
  user: '/.well-known/jwks.json',
  order: '/api/v1/products?size=1',
  coupon: '/api/v1/users/me/coupons',
  notification: '/api/v1/users/me/notifications',
  catalog: '/api/v1/catalog/popular',
  display: '/api/v1/display/exhibitions/0',
};

const $ = (id) => document.getElementById(id);
const sleep = (millis) => new Promise((resolve) => setTimeout(resolve, millis));
const show = (id, text) => { $(id).textContent = text; };
const state = { token: null, who: '로그인 안 함', payAmount: 0 };
const watches = {}; // 반영 시간 재기: 종류 → { label, since, done }
const loops = {}; // 반복 호출: 버튼 이름 → 타이머

// ---- 요청 한 곳: 모든 호출이 지나가며 로그 칸에 메서드·경로·상태·원문이 쌓인다 ----

function addLog({ who, method, path, body, status, millis, text }) {
  const now = new Date();
  const badge = document.createElement('span');
  badge.className = `status ${status >= 200 && status < 300 ? 'ok' : status >= 400 && status < 500 ? 'warn' : 'bad'}`;
  badge.textContent = status || '연결 실패';
  const head = document.createElement('div');
  const clock = `${now.toTimeString().slice(0, 8)}.${String(now.getMilliseconds()).padStart(3, '0')}`;
  head.append(`${clock} [${who}] ${method} ${path} `, badge, ` ${millis}ms`);
  const detail = document.createElement('pre');
  detail.textContent = `${body === undefined ? '' : `요청 ${JSON.stringify(body)}\n`}응답 ${text || '(본문 없음)'}`;
  const entry = document.createElement('div');
  entry.className = 'entry';
  entry.append(head, detail);
  $('log').append(entry);
  $('log').scrollTop = $('log').scrollHeight;
}

async function api(method, path, body, { token = state.token, who = state.who } = {}) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (token) headers.Authorization = `Bearer ${token}`;
  const started = performance.now();
  let status = 0;
  let text = '';
  try {
    const response = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
    status = response.status;
    text = await response.text();
  } catch (error) {
    text = String(error);
  }
  addLog({ who, method, path, body, status, millis: Math.round(performance.now() - started), text });
  let json = null;
  try {
    json = JSON.parse(text);
  } catch (notJson) {
    json = null; // 본문이 JSON이 아니면 원문(text)만 쓴다
  }
  return { status, text, json };
}

// ---- 화면 도우미 ----

function brief(result) {
  const json = result.json || {};
  const parts = [result.status, typeof json.status === 'string' ? json.status : null, json.code];
  if (json.rank != null) parts.push(`순번 ${json.rank}`);
  if (json.userCouponId != null) parts.push(`쿠폰 ${json.userCouponId}`);
  return parts.filter((part) => part != null && part !== '').join(' · ');
}

function idOf(id) {
  const value = Number($(id).value);
  if (!Number.isInteger(value) || value <= 0) throw new Error(`「${id}」 칸에 값이 필요합니다`);
  return value;
}

function renderTable(id, rows, columns) {
  const holder = $(id);
  holder.replaceChildren();
  if (!Array.isArray(rows) || rows.length === 0) return;
  const table = document.createElement('table');
  const head = table.insertRow();
  columns.forEach(([title]) => head.append(Object.assign(document.createElement('th'), { textContent: title })));
  rows.forEach((row) => {
    const line = table.insertRow();
    columns.forEach(([, pick]) => { line.insertCell().append(pick(row) ?? ''); });
  });
  holder.append(table);
}

function fillSelect(id, items, label, value) {
  $(id).replaceChildren(...items.map((item) => Object.assign(document.createElement('option'), { value: value(item), textContent: label(item) })));
}

function renderCheckout(result) {
  const sheet = result.json;
  if (!sheet?.checkoutId) return;
  $('checkout-id').value = sheet.checkoutId;
  state.payAmount = sheet.payAmount;
  $('pay-amount').textContent = `${sheet.payAmount}원${sheet.discountAmount ? ` (할인 ${sheet.discountAmount}원)` : ''}`;
  const options = [Object.assign(document.createElement('option'), { value: '', textContent: sheet.couponsAvailable ? '쿠폰 안 씀' : '쿠폰 서비스를 쓸 수 없음' })];
  sheet.coupons.forEach((coupon) => options.push(Object.assign(document.createElement('option'), { value: coupon.userCouponId, textContent: `${coupon.userCouponId} · ${coupon.name} · -${coupon.discountAmount}원 → ${coupon.payAmount}원` })));
  $('coupon-select').replaceChildren(...options);
  $('coupon-select').value = sheet.selectedUserCouponId ?? '';
  renderTable('checkout-table', sheet.items, [['sku', (item) => item.skuId], ['상품', (item) => item.name], ['단가', (item) => item.unitPrice], ['수량', (item) => item.quantity], ['금액', (item) => item.lineAmount], ['지금 가격', (item) => (item.priceChanged ? `${item.currentUnitPrice} (바뀜)` : item.currentUnitPrice)]]);
}

function startWatch(kind, label, done) {
  watches[kind] = { label, done, since: performance.now() };
  show(`${kind}-watch`, `${label} 반영을 기다리는 중…`);
}

function checkWatch(kind, result) {
  const watch = watches[kind];
  if (!watch || !watch.done(result)) return;
  delete watches[kind];
  show(`${kind}-watch`, `${watch.label} 반영까지 ${((performance.now() - watch.since) / 1000).toFixed(1)}초`);
}

function reportError(name, error) {
  addLog({ who: '화면', method: 'JS', path: name, status: 0, millis: 0, text: String(error.message || error) });
}

function toggleLoop(name, button, run, millis) {
  if (loops[name]) {
    clearInterval(loops[name]);
    delete loops[name];
    button.textContent = button.dataset.label;
    return;
  }
  const tick = () => run().catch((error) => reportError(name, error));
  button.textContent = '멈추기';
  tick();
  loops[name] = setInterval(tick, millis);
}

async function retryTooMany(call) {
  let result = await call();
  for (let attempt = 0; attempt < 20 && result.status === 429; attempt++) {
    await sleep(700); // gateway 가입·로그인 한도(초당 2)에 걸리면 기다렸다가 다시
    result = await call();
  }
  return result;
}

// ---- 0 시작 ----

async function login(name) {
  const account = ACCOUNTS[name];
  state.token = null; // 전환이 실패해도 이전 계정의 권한이 남아 결과를 거꾸로 읽지 않게 먼저 비운다
  state.who = '로그인 안 함';
  show('who', `${name} 로그인 중`);
  const result = await api('POST', '/api/v1/auth/tokens', account, { token: null, who: name });
  if (result.status !== 200) {
    show('who', `${name} 로그인 실패(${brief(result)})`);
    return;
  }
  state.token = result.json.accessToken;
  state.who = name;
  show('who', `현재 사용자 ${name} (${account.email})`);
}

async function health() {
  const holder = $('health-out');
  holder.replaceChildren();
  for (const [service, path] of Object.entries(PROBES)) {
    const result = await api('GET', path, undefined, { token: null, who: '상태' });
    const pill = document.createElement('span');
    const alive = result.status > 0 && result.status < 500;
    pill.className = `pill ${alive ? 'ok' : 'bad'}`;
    pill.textContent = `${service} ${result.status || '연결 실패'}`;
    holder.append(pill);
  }
}

// ---- 2 선착순 쿠폰 ----

const firstPath = (suffix) => `/api/v1/coupon-templates/${idOf('first-id')}${suffix}`;

async function pollFirst(path, keepWaiting, pollMillis, out) {
  for (let round = 0; round < 120; round++) {
    const result = await api('GET', path);
    show(out, brief(result));
    if (!keepWaiting(result) || !$('first-auto').checked) return result;
    await sleep(pollMillis(result));
  }
  return null;
}

async function crowdMember(number, stamp) {
  const who = `손님${number}`;
  const account = { email: `demo-crowd-${stamp}-${number}@commerce.local`, password: PASSWORD };
  await retryTooMany(() => api('POST', '/api/v1/users', { ...account, name: who }, { token: null, who }));
  const logged = await retryTooMany(() => api('POST', '/api/v1/auth/tokens', account, { token: null, who }));
  return { who, token: logged.json?.accessToken };
}

async function crowdEnter(member, base) {
  const call = (method, path) => retryTooMany(() => api(method, path, undefined, { token: member.token, who: member.who }));
  let queue = await call('POST', `${base}/queue`);
  for (let round = 0; round < 60 && queue.json?.status === 'WAITING'; round++) {
    await sleep(queue.json.pollAfterMs || 1000);
    queue = await call('GET', `${base}/queue/me`);
  }
  const entered = await call('POST', `${base}/entries`);
  let outcome = entered.json?.code ?? entered.status;
  for (let round = 0; round < 30 && entered.status === 202; round++) {
    const result = await call('GET', `${base}/entries/me`);
    outcome = result.json?.status;
    if (outcome === 'ISSUED' || outcome === 'REJECTED') break;
    await sleep(700);
  }
  return { who: member.who, queue: brief(queue), entry: entered.status, outcome };
}

// ---- 동작 표: 버튼의 data-do 값과 이름이 같다 ----

const actions = {
  login: (button) => login(button.dataset.account),
  async me() {
    const result = await api('GET', '/api/v1/users/me');
    show('me-out', `${brief(result)}${result.json?.email ? ` · ${result.json.email} · userId ${result.json.userId}` : ''}`);
  },
  health,
  logClear() { $('log').replaceChildren(); },

  // 1 주문·결제
  async products() {
    const result = await api('GET', '/api/v1/products?size=50');
    fillSelect('product-select', result.json?.items ?? [], (item) => `${item.productId} · ${item.name} · ${item.price}원${item.soldOut ? ' · 품절' : ''}`, (item) => item.productId);
    await actions.skus();
  },
  async skus() {
    if (!$('product-select').value) return;
    const result = await api('GET', `/api/v1/products/${$('product-select').value}`);
    fillSelect('sku-select', result.json?.skus ?? [], (sku) => `sku ${sku.skuId} · ${[sku.firstOptionValue, sku.secondOptionValue].filter(Boolean).join('/') || '기본'} · ${sku.price}원${sku.soldOut ? ' · 품절' : ''}`, (sku) => sku.skuId);
  },
  async cartAdd() { show('order-out', brief(await api('POST', `/api/v1/cart/items/${idOf('sku-select')}`, { quantity: idOf('cart-quantity') }))); },
  async cartRemove() { show('order-out', brief(await api('DELETE', `/api/v1/cart/items/${idOf('sku-select')}`))); },
  async cartShow() {
    const result = await api('GET', '/api/v1/cart');
    show('order-out', brief(result));
    renderTable('cart-table', result.json, [['주문', (line) => Object.assign(document.createElement('input'), { type: 'checkbox', className: 'cart-pick', value: line.skuId, checked: line.purchasable })], ['sku', (line) => line.skuId], ['상품', (line) => line.name], ['수량', (line) => line.quantity], ['가격', (line) => line.price], ['구매 가능', (line) => (line.purchasable ? '예' : line.unavailableReason)]]);
  },
  async checkoutCreate() {
    if (!document.querySelector('#cart-table .cart-pick')) await actions.cartShow(); // 줄을 아직 안 불러왔으면 먼저 불러와 살 수 있는 줄에 체크해 둔다
    const skuIds = [...document.querySelectorAll('#cart-table .cart-pick:checked')].map((box) => Number(box.value));
    const result = await api('POST', '/api/v1/checkouts', { skuIds });
    show('order-out', brief(result));
    renderCheckout(result);
  },
  async checkoutShow() {
    const result = await api('GET', `/api/v1/checkouts/${idOf('checkout-id')}`);
    show('order-out', `${brief(result)}${result.json?.priceChanged ? ' · 가격이 바뀜' : ''}${result.json?.purchasable === false ? ' · 재고·판매 상태 확인 필요' : ''}`);
    renderCheckout(result);
  },
  async checkoutCoupon() { // 쿠폰 칸을 바꾸면 쿠폰을 잡지 않고 금액만 다시 계산한다
    const coupon = $('coupon-select').value;
    const result = await api('PUT', `/api/v1/checkouts/${idOf('checkout-id')}/coupon`, { userCouponId: coupon ? Number(coupon) : null });
    show('order-out', brief(result));
    renderCheckout(result);
  },
  async checkoutPay() {
    const result = await api('POST', `/api/v1/checkouts/${idOf('checkout-id')}/orders`, { expectedAmount: state.payAmount });
    show('order-out', `${brief(result)}${result.status === 409 ? ' · 주문서가 달라졌습니다. 「주문서 조회」로 다시 보세요' : ''} · 금액 ${result.json?.amount ?? '-'}원`);
    if (result.json?.orderId) $('order-id').value = result.json.orderId;
    if (result.json?.attemptId) {
      $('attempt-id').value = result.json.attemptId;
      $('amount').value = result.json.amount;
    }
  },
  async orderShow() {
    const result = await api('GET', `/api/v1/orders/${idOf('order-id')}`);
    show('order-out', `${brief(result)} · 결제 ${result.json?.paidAmount ?? '-'}원 · 시도 ${(result.json?.attempts ?? []).map((attempt) => attempt.status).join(', ')}`);
  },
  async couponIssue() {
    const result = await api('POST', `/api/v1/coupon-templates/${idOf('normal-id')}/issue`);
    show('order-out', brief(result));
    if (result.status === 200 && $('checkout-id').value) await actions.checkoutShow();
  },
  async prepare() { // 결제가 실패한 뒤 같은 주문에서 쿠폰을 바꿔 다시 준비할 때 쓴다
    const coupon = $('coupon-select').value;
    const result = await api('POST', `/api/v1/orders/${idOf('order-id')}/payments/prepare`, { userCouponId: coupon ? Number(coupon) : null });
    show('order-out', `${brief(result)} · 금액 ${result.json?.amount ?? '-'}원`);
    if (result.json?.attemptId) {
      $('attempt-id').value = result.json.attemptId;
      $('amount').value = result.json.amount;
    }
  },
  async confirm() {
    const orderId = idOf('order-id');
    const attemptId = $('attempt-id').value;
    const amount = idOf('amount');
    const before = await api('GET', '/api/v1/users/me/notifications');
    const known = Array.isArray(before.json) ? before.json.length : 0;
    const authenticated = await api('POST', '/dev/toss/authenticate', { orderId: attemptId, amount });
    if (!authenticated.json?.paymentKey) {
      show('order-out', `승인 키를 못 받았습니다(${brief(authenticated)})`);
      return;
    }
    const fault = document.querySelector('input[name=pg-outcome]:checked').value;
    if (fault) { // 왜: 가짜 PG는 다음 승인 한 번에만 이 결과를 쓰므로 승인 요청 바로 앞에서 건다
      const injected = await api('POST', '/dev/toss/faults', { fault });
      if (injected.status !== 200) {
        show('order-out', `결제 결과를 못 걸었습니다(${brief(injected)})`);
        return;
      }
    }
    const result = await api('POST', `/api/v1/orders/${orderId}/payments/confirm`, { paymentKey: authenticated.json.paymentKey, paymentAttemptId: attemptId, amount });
    show('order-out', `${brief(result)}${result.status === 202 ? ' · 접수만 됨, 「주문 조회」로 확정을 기다립니다' : ''}`);
    startWatch('notification', '결제 알림 도착', (view) => Array.isArray(view.json) && view.json.length > known);
  },

  // 2 선착순 쿠폰
  async firstCreate() {
    const result = await api('POST', '/api/v1/coupon-templates', {
      name: `데모 선착순 ${new Date().toTimeString().slice(0, 8)}`,
      discountType: 'FIXED', discountValue: 1000, minOrderAmount: 0, maxIssueCount: idOf('first-quantity'), validDays: 30, firstCome: true, waitingRoom: true,
    });
    show('first-out', brief(result));
    if (result.json?.templateId) $('first-id').value = result.json.templateId;
  },
  async queueJoin() { show('first-out', brief(await api('POST', firstPath('/queue')))); },
  async queuePosition() {
    await pollFirst(firstPath('/queue/me'), (result) => result.json?.status === 'WAITING', (result) => result.json.pollAfterMs || 1000, 'first-out');
  },
  async firstEnter() { show('first-out', brief(await api('POST', firstPath('/entries')))); },
  async firstResult() {
    await pollFirst(firstPath('/entries/me'), (result) => result.json?.status === 'PENDING', () => 500, 'first-out');
  },
  async myCoupons() {
    const result = await api('GET', '/api/v1/users/me/coupons');
    show('first-out', brief(result));
    renderTable('coupon-table', result.json, [['쿠폰 id', (coupon) => coupon.userCouponId], ['템플릿', (coupon) => coupon.templateId], ['상태', (coupon) => coupon.status], ['출처', (coupon) => coupon.source], ['만료', (coupon) => coupon.expiresAt]]);
  },
  async crowd() {
    const base = firstPath('');
    const count = Math.min(idOf('crowd-count'), 20);
    const stamp = Date.now();
    show('crowd-out', `사용자 ${count}명을 만드는 중…`);
    const members = [];
    for (let number = 1; number <= count; number++) members.push(await crowdMember(number, stamp));
    show('crowd-out', '동시에 응모하는 중…');
    const rows = await Promise.all(members.map((member) => crowdEnter(member, base)));
    const issued = rows.filter((row) => row.outcome === 'ISSUED').length;
    show('crowd-out', `${count}명 중 발급 ${issued}명, 나머지 ${count - issued}명\n${rows.map((row) => `${row.who}: 대기열 ${row.queue} → 응모 ${row.entry} → ${row.outcome}`).join('\n')}`);
  },

  // 3 전시·검색
  async exList() {
    const result = await api('GET', '/api/v1/display/admin/exhibitions?size=50');
    fillSelect('ex-select', result.json?.items ?? [], (item) => `${item.exhibitionId} · ${item.status} · ${item.title}`, (item) => item.exhibitionId);
  },
  async exEdit() {
    const id = idOf('ex-select');
    const current = await api('GET', `/api/v1/display/admin/exhibitions/${id}`);
    if (current.status !== 200) return;
    const { startAt, endAt, sections, version } = current.json;
    const title = `${current.json.title.replace(/ · \d\d:\d\d:\d\d$/, '')} · ${new Date().toTimeString().slice(0, 8)}`;
    const result = await api('PUT', `/api/v1/display/admin/exhibitions/${id}`, { title, startAt, endAt, sections, expectedVersion: version });
    if (result.status === 200) startWatch('exhibition', `제목 수정(${title})`, (view) => view.json?.title === title);
  },
  async exPublish() {
    const id = idOf('ex-select');
    const current = await api('GET', `/api/v1/display/admin/exhibitions/${id}`);
    if (current.status !== 200) return;
    const result = await api('POST', `/api/v1/display/admin/exhibitions/${id}/publish`, { expectedVersion: current.json.version });
    if (result.status === 200) startWatch('exhibition', '공개', (view) => view.status === 200);
  },
  async exWithdraw() {
    const result = await api('POST', `/api/v1/display/admin/exhibitions/${idOf('ex-select')}/withdraw`);
    if (result.status === 200) startWatch('exhibition', '내리기(404)', (view) => view.status === 404);
  },
  async exView() {
    const result = await api('GET', `/api/v1/display/exhibitions/${idOf('ex-select')}`, undefined, { token: null, who: '손님' });
    const json = result.json || {};
    show('view-out', `${brief(result)}${json.title ? ` · ${json.title} · v${json.version} · asOf ${json.asOf}${json.stale ? ' · stale' : ''}` : ''}`);
    checkWatch('exhibition', result);
  },
  exLoop: (button) => toggleLoop('exLoop', button, actions.exView, 1000),
  async search() {
    const keyword = encodeURIComponent($('keyword').value);
    const result = await api('GET', `/api/v1/catalog/search?keyword=${keyword}&size=10`, undefined, { token: null, who: '손님' });
    const json = result.json || {};
    show('search-out', `${brief(result)} · ${json.items?.length ?? 0}건 · ${json.source ?? ''}`);
    checkWatch('search', result);
  },
  searchLoop: (button) => toggleLoop('searchLoop', button, actions.search, 1000),
  async popular() {
    const result = await api('GET', '/api/v1/catalog/popular?limit=10', undefined, { token: null, who: '손님' });
    show('search-out', `${brief(result)} · ${(result.json?.items ?? []).map((item) => `${item.rank}.${item.name}`).join(' ')}`);
  },
  async searchProduct() {
    const word = `q${Date.now().toString(36)}`;
    const name = `데모검색 ${word}`;
    const result = await api('POST', '/api/v1/products', { name, price: 12000, stock: 10 });
    if (result.status !== 200) return;
    $('keyword').value = word;
    startWatch('search', `새 상품 색인(${name})`, (view) => (view.json?.items ?? []).some((item) => item.name === name));
  },

  // 4 알림
  async notifications() {
    const result = await api('GET', '/api/v1/users/me/notifications');
    show('notification-out', `${brief(result)} · ${Array.isArray(result.json) ? result.json.length : 0}건`);
    renderTable('notification-table', result.json, [['id', (item) => item.id], ['종류', (item) => item.type], ['내용', (item) => item.message], ['상태', (item) => item.status], ['주문', (item) => item.orderId]]);
    checkWatch('notification', result);
  },
  notificationLoop: (button) => toggleLoop('notificationLoop', button, actions.notifications, 2000),
};

// ---- 연결 ----

document.addEventListener('click', async (event) => {
  const tab = event.target.closest('[data-tab]');
  if (tab) {
    document.querySelectorAll('[data-tab]').forEach((other) => other.classList.toggle('on', other === tab));
    document.querySelectorAll('[data-panel]').forEach((panel) => { panel.hidden = panel.dataset.panel !== tab.dataset.tab; });
    return;
  }
  const button = event.target.closest('[data-do]');
  if (!button) return;
  try {
    await actions[button.dataset.do](button);
  } catch (error) {
    reportError(button.dataset.do, error);
  }
});
$('product-select').addEventListener('change', () => actions.skus());
$('coupon-select').addEventListener('change', () => actions.checkoutCoupon().catch((error) => reportError('checkoutCoupon', error)));

const params = new URLSearchParams(location.search);
if (params.get('first')) $('first-id').value = params.get('first');
if (params.get('normal')) $('normal-id').value = params.get('normal');
