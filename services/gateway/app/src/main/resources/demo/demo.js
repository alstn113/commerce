'use strict';
// commerce 데모 쇼핑몰 화면. 빌드가 없고, 요청은 모두 같은 출처(gateway)로 가며, JWT는 이 페이지 메모리에만 둔다.
// 화면은 해시 라우팅(#/…)이다. 쇼핑 화면에는 개발 요소가 없고, 요청 로그·다른 사람들 활동(봇)·가짜 PG 결과·admin 도구·시드와 상태는 오른쪽 「개발 도구」 패널의 탭에 모았다.
// 패널은 쇼핑 화면과 같은 줄에 놓여(펼치면 화면이 줄어듦) 아무것도 가리지 않고, 폭 900px 미만에서만 오른쪽에서 밀려 나오는 서랍이 된다.

const PASSWORD = 'demo-pass-1234';
// 왜: admin 비밀번호는 user 서비스의 local 설정 값과 같아야 한다(시드의 DEMO_ADMIN_PASSWORD 기본값도 같은 값).
const SHOPPER_LABELS = { A: '내 계정', B: '고객 B', C: '고객 C' };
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
const UNAVAILABLE = { PRODUCT_DELETED: '판매 종료', PRODUCT_SUSPENDED: '판매 중지', SKU_DELETED: '판매 종료', SKU_SUSPENDED: '판매 중지', OUT_OF_STOCK: '품절' };
const ORDER_STATUS = { PENDING: ['결제 대기', 'warn'], PAYING: ['결제 중', 'warn'], PAID: ['결제 완료', 'ok'], HOLD: ['확인 중', 'warn'], CANCELED: ['취소됨', 'bad'], EXPIRED: ['만료', ''] };
const ATTEMPT_STATUS = { RESERVING: '결제 준비 중', READY: '결제 대기', PAYING: '승인 요청 중', UNKNOWN: '결과 확인 중', APPROVED: '승인됨', RELEASING: '취소 처리 중', CLOSED: '종료', CANCELED: '승인 취소됨', MANUAL_REVIEW: '담당자 확인 중' };
const NOTICE_TYPE = { ORDER_PAID: '결제 완료', PAYMENT_FAILED: '결제 실패', ORDER_PARTIALLY_CANCELED: '부분 취소', ORDER_CANCELED: '주문 취소', ORDER_EXPIRED: '주문 만료', COUPON_COMPENSATED: '보상 쿠폰' };
const NOTICE_STATUS = { PENDING: '보내는 중', SENDING: '보내는 중', SENT: '보냄', DEAD: '보내지 못함' };
const MESSAGES = {
  OUT_OF_STOCK: '재고가 부족합니다', SKU_UNAVAILABLE: '판매 중이 아닌 상품이 있습니다', CART_LIMIT_EXCEEDED: '장바구니 한도를 넘었습니다',
  CART_EMPTY: '구매할 상품을 골라 주세요', CHECKOUT_PRICE_CHANGED: '가격이 바뀌었습니다. 장바구니에서 다시 구매하기를 눌러 주세요', CHECKOUT_AMOUNT_MISMATCH: '결제 금액이 달라졌습니다. 주문서를 다시 확인해 주세요',
  CHECKOUT_EXPIRED: '주문서가 만료되었습니다', CHECKOUT_ALREADY_ORDERED: '이미 주문한 주문서입니다', COUPON_NOT_APPLICABLE: '이 주문서에 쓸 수 없는 쿠폰입니다', COUPON_UNAVAILABLE: '쿠폰 서비스를 지금 쓸 수 없습니다',
  CARD_DECLINED: '카드사가 결제를 거절했습니다', AMOUNT_TAMPERED: '결제 금액이 맞지 않습니다', PG_UNAVAILABLE: 'PG를 지금 쓸 수 없습니다', ORDER_EXPIRED: '주문이 만료되었습니다',
  ORDER_NOT_CANCELABLE: '취소할 수 없는 주문입니다', BAD_CANCEL_QUANTITY: '취소 수량이 올바르지 않습니다', CANCEL_NEEDS_REVIEW: '자동으로 취소할 수 없어 확인이 필요합니다', IDEMPOTENCY_KEY_REUSED: '같은 취소 키로 다른 요청을 보냈습니다',
  ALREADY_ISSUED: '이미 받은 쿠폰입니다', SOLD_OUT: '모두 소진되었습니다', ALREADY_ENTERED: '이미 응모했습니다', NOT_ADMITTED: '아직 입장하지 못했습니다', UNAUTHORIZED: '로그인이 필요하거나 토큰이 만료되었습니다',
};
const BOT_NAMES = ['D', 'E', 'F']; // 봇 가명: 「고객 D」…
const BOT_GAP = 250; // 봇 요청 사이 최소 간격(ms). 봇이 보내는 요청 전체가 order 쓰기 제한(주소당 초당 5) 안에 들어가게 한다
// 시드 상품만으로는 팔리는 상품이 하나뿐이라 랭킹이 오르내리지 않는다. 팔리는 상품이 5개 미만이면 admin 봇이 이 예시 상품을 만든다(이름이 있으면 건너뜀). 한정판은 재고가 적어 품절이 보인다
const BOT_PRODUCTS = [['무선 이어폰 프로', 59000, 40], ['스테인리스 텀블러', 18000, 40], ['캔버스 백팩', 39000, 30], ['미니 보조배터리', 24000, 30], ['한정판 머그컵 세트', 15000, 8], ['데스크 램프', 32000, 25]];
const SEARCH_PRODUCTS = [
  { name: '코튼 와플 블랭킷', category: '리빙', price: 24000, stock: 18 },
  { name: '포켓 트래블 파우치', category: '여행', price: 12000, stock: 24 },
  { name: '무광 세라믹 플레이트', category: '주방', price: 16000, stock: 16 },
];
const ADMIN_TITLES = ['이번 주 추천 상품', '일상에서 자주 쓰는 물건', '가볍게 챙기는 소지품', '새로 둘러볼 상품'];

const $ = (id) => document.getElementById(id);
const sleep = (millis) => new Promise((resolve) => setTimeout(resolve, millis));
const show = (id, text) => { $(id).textContent = text; };
const esc = (text) => String(text ?? '').replace(/[&<>"']/g, (char) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[char]);
const won = (amount) => `${Number(amount ?? 0).toLocaleString('ko-KR')}원`;
const hue = (text) => [...String(text)].reduce((sum, char) => (sum * 31 + char.codePointAt(0)) % 360, 7);
const icon = (name) => `<svg class="i" aria-hidden="true"><use href="#i-${name}"/></svg>`;
const initial = (name) => { const words = String(name).trim().split(/\s+/); return [...(words[1] ?? words[0] ?? '')][0] ?? ''; };
const thumb = (name, size = '') => `<div class="thumb ${size}" style="--h:${hue(name)}" aria-hidden="true"><span>${esc(initial(name))}</span></div>`;
const pick = (list) => list[Math.floor(Math.random() * list.length)];
const clock = () => new Date().toTimeString().slice(0, 8);
const newKey = () => (globalThis.crypto?.randomUUID ? crypto.randomUUID() : `${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}`);
const view = $('view');
const guest = { token: null, who: '손님' };
const state = { token: null, who: '로그인 안 함', cartCount: 0, notifTotal: 0, notifSeen: 0, unpicked: new Set(), checkout: null, payment: null, result: null, home: null, gen: 0 };
const watches = {}; // 반영 시간 재기: 종류 → { label, since, done }
const loops = {}; // 반복 호출: 버튼 이름 → 타이머

// ---- 요청 한 곳: 모든 호출이 지나가며 로그 칸에 메서드·경로·상태·원문이 쌓인다 ----

function logSection(label, value) {
  const section = document.createElement('section');
  const heading = document.createElement('p');
  heading.textContent = label;
  const content = document.createElement('pre');
  content.textContent = value;
  section.append(heading, content);
  return section;
}

function addLog({ who, method, path, body, headers, status, millis, text, json, tag }) {
  const now = new Date();
  const badge = document.createElement('span');
  badge.className = `status ${status >= 200 && status < 300 ? 'ok' : status >= 400 && status < 500 ? 'warn' : 'bad'}`;
  badge.textContent = status || '연결 실패';
  const head = document.createElement('summary');
  const stamp = `${now.toTimeString().slice(0, 8)}.${String(now.getMilliseconds()).padStart(3, '0')}`;
  if (tag) head.append(Object.assign(document.createElement('span'), { className: 'tagmark', textContent: tag === 'bot' ? '봇' : '자동' }));
  head.append(`${stamp} [${who}] ${method} ${path} `, badge, ` ${millis}ms`);
  const entry = document.createElement('details');
  entry.className = `entry${tag ? ` ${tag}` : ''}`;
  entry.append(head);
  if (headers && Object.keys(headers).length) entry.append(logSection('헤더', JSON.stringify(headers, null, 2)));
  if (body !== undefined) {
    const loggedBody = body?.password === undefined ? body : { ...body, password: '[숨김]' };
    entry.append(logSection('요청', JSON.stringify(loggedBody, null, 2)));
  }
  let loggedResponse = json;
  if (json?.accessToken !== undefined || json?.refreshToken !== undefined) {
    loggedResponse = { ...json };
    if (Object.hasOwn(json, 'accessToken')) loggedResponse.accessToken = '[숨김]';
    if (Object.hasOwn(json, 'refreshToken')) loggedResponse.refreshToken = '[숨김]';
  }
  entry.append(logSection('응답', json === undefined ? text || '본문 없음' : JSON.stringify(loggedResponse, null, 2)));
  const log = $('log');
  const follow = log.scrollHeight - log.scrollTop - log.clientHeight < 48; // 위로 올려 읽는 중이면 따라 내려가지 않는다
  log.append(entry);
  while (log.childElementCount > 600) log.firstElementChild.remove(); // 봇이 오래 돌아도 로그가 끝없이 커지지 않게 한다
  if (follow) log.scrollTop = log.scrollHeight;
  $('log-count').textContent = log.childElementCount;
}

// tag: 'bot'(다른 사람들 활동) · 'auto'(화면 자동 새로고침). 로그에서 걸러 낼 때 쓴다
async function api(method, path, body, { token = state.token, who = state.who, headers: extra, tag } = {}) {
  const headers = { ...extra };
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
  let json;
  try {
    json = JSON.parse(text);
  } catch (notJson) {
    json = undefined;
  }
  addLog({ who, method, path, body, headers: extra, status, millis: Math.round(performance.now() - started), text, json, tag });
  if (method !== 'GET' && tag !== 'bot' && who !== OPS.who) stockAfterWrite(method, path); // 재고 탭: 내 쓰기 요청 뒤 재고가 바뀌었는지 본다
  return { status, text, json: json ?? null };
}

// ---- 화면 도우미 ----

function brief(result) {
  const json = result.json || {};
  const parts = [result.status, typeof json.status === 'string' ? json.status : null, json.code];
  if (json.rank != null) parts.push(`순번 ${json.rank}`);
  if (json.userCouponId != null) parts.push(`쿠폰 ${json.userCouponId}`);
  return parts.filter((part) => part != null && part !== '').join(' · ');
}

const errorText = (result) => MESSAGES[result.json?.code] || result.json?.code || (result.status ? `요청이 실패했습니다(${result.status})` : 'gateway에 연결하지 못했습니다');

function idOf(id) {
  const value = Number($(id).value);
  if (!Number.isInteger(value) || value <= 0) throw new Error(`「${id}」 칸에 값이 필요합니다`);
  return value;
}

// 토스트: 오른쪽 위에 최대 둘, 2~3초. kind: 'bad'(오류, 조금 더 길게) · 'live'(다른 사람들 활동, 패널 피드에도 남음)
const TOAST_MAX = 2;
function dismissToast(box) {
  if (box.classList.contains('out')) return;
  box.classList.add('out');
  setTimeout(() => box.remove(), 160);
}

function toast(text, { kind = '', href, label } = {}) {
  const shown = [...$('toasts').children].filter((box) => !box.classList.contains('out'));
  if (shown.length >= TOAST_MAX) {
    const stale = shown.find((box) => box.classList.contains('live'));
    if (stale) dismissToast(stale);
    else if (kind === 'live') return; // 결과·오류 알림이 둘 떠 있으면 활동 알림은 양보한다(피드에는 남는다)
    else dismissToast(shown[0]);
  }
  const box = Object.assign(document.createElement('div'), { className: `toast ${kind}` });
  box.append(text);
  if (href) box.append(Object.assign(document.createElement('a'), { href, textContent: label }));
  $('toasts').append(box);
  setTimeout(() => dismissToast(box), kind === 'bad' ? 3600 : 2800);
}

function fillSelect(id, items, label, value) {
  $(id).replaceChildren(...items.map((item) => Object.assign(document.createElement('option'), { value: value(item), textContent: label(item) })));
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
  toast(String(error.message || error), { kind: 'bad' });
}

function toggleLoop(name, button, run, millis) {
  const loop = (loops[name] ??= { enabled: false, running: false });
  loop.enabled = !loop.enabled;
  button.textContent = loop.enabled ? '멈추기' : button.dataset.label;
  if (!loop.enabled) {
    clearTimeout(loop.timer);
    return;
  }
  if (loop.running) return;
  const tick = async () => {
    loop.running = true;
    try {
      await run();
    } catch (error) {
      reportError(name, error);
    } finally {
      loop.running = false;
      if (loop.enabled) loop.timer = setTimeout(tick, millis);
    }
  };
  tick();
}

async function retryTooMany(call) {
  let result = await call();
  for (let attempt = 0; attempt < 20 && result.status === 429; attempt++) {
    await sleep(700); // gateway 가입·로그인 한도(초당 2)에 걸리면 기다렸다가 다시
    result = await call();
  }
  return result;
}

// 가짜 PG는 「다음 승인 한 번」에 결과를 걸기 때문에, 결과를 거는 쪽과 승인하는 쪽이 한 줄로 서야 봇의 승인이 사이에 끼지 않는다
let pgChain = Promise.resolve();
function pgLock(work) {
  const run = pgChain.then(work);
  pgChain = run.then(() => undefined, () => undefined);
  return run;
}

// ---- 머리줄: 사용자·개수 ----

function renderBadges() {
  const cart = $('cart-count');
  cart.hidden = !(state.token && state.cartCount > 0);
  cart.textContent = state.cartCount;
  const unread = Math.max(0, state.notifTotal - state.notifSeen);
  const bell = $('notif-count');
  bell.hidden = !(state.token && unread > 0);
  bell.textContent = unread;
}

function renderUser(label) {
  const on = Boolean(state.token);
  $('who-label').textContent = label ?? (on ? SHOPPER_LABELS[state.who] : '로그인');
  $('user-btn').setAttribute('aria-label', $('who-label').textContent);
  $('who-detail').textContent = on ? SHOPPER_LABELS[state.who] : '쇼핑 계정';
  document.querySelectorAll('#user-menu [data-account]').forEach((button) => button.classList.toggle('on', on && button.dataset.account === state.who));
  document.querySelectorAll('#user-menu [data-needs-login]').forEach((button) => { button.hidden = !on; });
  renderBadges();
}

function closeMenu() {
  $('user-menu').hidden = true;
  $('user-btn').setAttribute('aria-expanded', 'false');
}

async function refreshCart() {
  const token = state.token;
  if (!token) return null;
  const result = await api('GET', '/api/v1/cart', undefined, { token });
  if (token !== state.token) return null;
  if (result.status === 200 && Array.isArray(result.json)) state.cartCount = result.json.length;
  renderBadges();
  return result;
}

async function refreshNotifications() {
  const token = state.token;
  if (!token) return null;
  const result = await api('GET', '/api/v1/users/me/notifications', undefined, { token });
  if (token !== state.token) return null;
  if (Array.isArray(result.json)) state.notifTotal = result.json.length;
  renderBadges();
  checkWatch('notification', result);
  return result;
}

// 결제·취소 뒤 알림이 올 때까지 잠깐(최대 15초) 알림을 다시 불러 머리줄 개수를 맞춘다
async function pollNotifications(known, label) {
  const token = state.token;
  if (!token) return;
  startWatch('notification', label, (result) => Array.isArray(result.json) && result.json.length > known);
  const watch = watches.notification;
  for (let round = 0; round < 15 && watches.notification === watch; round++) {
    await sleep(1000);
    if (token !== state.token || watches.notification !== watch) return;
    await refreshNotifications();
  }
  if (token === state.token && !watches.notification) toast(`${label}했습니다`, { href: '#/notifications', label: '알림 보기' });
}

// ---- 0 로그인 ----

let loginProductChoice;
let shopperSession = 0;

function resetShopper() {
  shopperSession++;
  state.gen++;
  Object.assign(state, {
    token: null, who: '로그인 안 함', cartCount: 0, notifTotal: 0, notifSeen: 0,
    order: null, checkout: null, payment: null, result: null, cancelPlan: null,
  });
  state.unpicked.clear();
  delete watches.notification;
  loginProductChoice = null;
}

async function login(name) {
  const account = ACCOUNTS[name];
  const selectedSku = view.querySelector('input[name=sku]:checked');
  const productChoice = selectedSku ? { hash: location.hash, skuId: selectedSku.value, quantity: $('pdp-qty').value } : null;
  const hadShopper = Boolean(state.token);
  resetShopper();
  const session = shopperSession;
  if (hadShopper && SHOPPER_PAGES.has(currentPage)) setView(null);
  renderUser('로그인 중');
  const result = await api('POST', '/api/v1/auth/tokens', account, { token: null, who: name });
  if (session !== shopperSession) return;
  if (result.status !== 200 || !result.json?.accessToken) {
    renderUser();
    loginProductChoice = productChoice;
    route();
    toast(`로그인하지 못했습니다. ${errorText(result)}`, { kind: 'bad' });
    return;
  }
  state.token = result.json.accessToken;
  state.who = name;
  renderUser();
  loginProductChoice = productChoice;
  route();
  await Promise.all([
    currentPage === 'cart' ? null : refreshCart(),
    currentPage === 'notifications' ? null : refreshNotifications(),
  ]);
}

function needLogin() {
  if (state.token) return false;
  toast('로그인 후 이용할 수 있습니다');
  $('user-menu').hidden = false;
  $('user-btn').setAttribute('aria-expanded', 'true');
  $('user-menu').querySelector('[data-account=A]').focus();
  return true;
}

function needLoginPage() {
  if (state.token) return true;
  setView(empty('로그인이 필요합니다', '쇼핑 계정으로 로그인하고 계속해 주세요.', '<button class="btn primary" data-do="login" data-account="A">로그인</button>'));
  return false;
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

// ---- 라우터 ----

const PURCHASE_LABELS = ['장바구니', '주문·결제', '주문 완료'];
const PURCHASE_STAGES = new Map([['cart', 0], ['checkout', 1], ['pay', 1], ['result', 1]]);
const SHOPPER_PAGES = new Set(['cart', 'checkout', 'pay', 'result', 'orders', 'me', 'my-coupons', 'notifications']);
let currentPage = '';

function purchaseProgress() {
  const stage = currentPage === 'result' && state.result?.kind === 'paid' ? 2 : PURCHASE_STAGES.get(currentPage);
  if (stage === undefined) return '';
  const steps = PURCHASE_LABELS.map((label, index) => {
    const number = String(index + 1).padStart(2, '0');
    const status = index < stage ? ' class="done"' : index === stage ? ' aria-current="step"' : '';
    return `<li${status}><span class="purchase-number" aria-hidden="true">${number}</span><span>${label}</span></li>`;
  }).join('');
  return `<ol class="purchase-progress" aria-label="구매 단계">${steps}</ol>`;
}

let renderedViewKey;
function setView(html) {
  const loading = html === null;
  const key = JSON.stringify([location.hash, state.who]);
  view.setAttribute('aria-busy', String(loading));
  view.inert = loading && renderedViewKey === key;
  if (view.inert) return;
  view.innerHTML = purchaseProgress() + (loading ? loadingView() : html);
  renderedViewKey = loading ? undefined : key;
}

function skeletonCards(count, layout = 'grid') {
  const card = '<div class="card"><div class="skeleton-thumb"></div><div class="card-body"><div class="skeleton-name"></div><div class="skeleton-line short"></div></div></div>';
  return `<div class="${layout}">${card.repeat(count)}</div>`;
}

function skeletonLayout(page) {
  const heading = '<div class="skeleton-line skeleton-heading"></div>';
  const lines = '<div class="skeleton-line"></div><div class="skeleton-line short"></div>';
  const columns = `<div class="cols"><div class="panel skeleton-panel">${lines.repeat(3)}</div><div class="summary skeleton-panel">${lines.repeat(2)}</div></div>`;
  switch (page) {
    case 'exhibitions':
      return `<div class="hero exhibition-hero">${lines}</div><section class="block">${heading}${skeletonCards(6)}</section>`;
    case 'product':
      return `<div class="pdp"><div class="skeleton-thumb"></div><div class="skeleton-panel">${heading}${lines.repeat(3)}</div></div>`;
    case 'cart':
    case 'checkout':
      return `${page === 'checkout' ? '<div class="checkout-back skeleton-back"><div class="skeleton-line"></div></div>' : ''}${heading}${columns}`;
    case 'me':
      return accountView();
    case 'coupons':
    case 'coupon':
    case 'event':
    case 'my-coupons': {
      const offer = page !== 'my-coupons';
      const action = offer
        ? '<div class="coupon-offer-button skeleton-line"></div><div class="coupon-offer-status"></div>'
        : '<div class="skeleton-line short"></div>';
      const card = `<div class="coupon-card${offer ? ' coupon-offer' : ''}"><div class="coupon-card-main"><div class="coupon-card-details">${lines}</div></div><div class="coupon-card-side">${action}</div></div>`;
      return `<div class="coupon-page">${heading}<div class="coupon-rows">${card.repeat(2)}</div></div>`;
    }
    case 'orders':
      return heading + `<div class="order-card"><div class="grow">${lines}</div></div>`.repeat(3);
    case 'notifications':
      return heading + `<div class="panel">${`<div class="notice-item"><div class="grow">${lines}</div></div>`.repeat(3)}</div>`;
    default:
      return `${heading}<div class="panel skeleton-panel">${lines.repeat(4)}</div>`;
  }
}

function loadingView() {
  return `<div class="view-loading" role="status" aria-label="불러오는 중"><div aria-hidden="true">${skeletonLayout(currentPage)}</div></div>`;
}

function buttonProgress(label) {
  return `<span class="button-label">${esc(label)}</span><span class="spin loading-delayed" aria-hidden="true"></span>`;
}
const empty = (title, text = '', extra = '') => `<div class="empty">${icon('box')}<h2>${esc(title)}</h2><p>${esc(text)}</p>${extra}</div>`;
const alive = (my) => my === state.gen; // 화면을 그리는 중에 다른 화면으로 가면 늦게 온 응답과 반복 호출을 버린다

const PAGES = {
  '': pageHome, search: pageSearch, products: pageProducts, product: pageProduct, exhibitions: pageExhibition, cart: pageCart,
  checkout: pageCheckout, pay: pagePg, result: pageResult, orders: pageOrders, me: pageMe, 'my-coupons': pageMyCoupons,
  coupons: pageCoupons,
  coupon: (my, [id]) => pageCoupons(my, ['normal', id]),
  event: (my, [id]) => pageCoupons(my, ['first', id ?? $('first-id').value]),
  notifications: pageNotifications, admin: pageAdmin,
};

let checkoutExpiryTimer;
let previousRouteHash;
function route() {
  clearTimeout(checkoutExpiryTimer);
  if (couponDialog.open) couponDialog.close();
  closeMenu();
  const hash = location.hash;
  const [requested, ...args] = hash.replace(/^#\/?/, '').split('/').map((part) => {
    try { return decodeURIComponent(part); } catch { return part; }
  });
  const name = Object.hasOwn(PAGES, requested) ? requested : '';
  currentPage = name;
  const my = ++state.gen;
  const isAdmin = name === 'admin';
  document.documentElement.classList.toggle('admin-workspace', isAdmin);
  $('shop-header').hidden = isAdmin;
  $('shop-nav').hidden = isAdmin;
  document.querySelectorAll('[data-workspace]').forEach((link) => {
    if ((link.dataset.workspace === 'admin') === isAdmin) link.setAttribute('aria-current', 'page');
    else link.removeAttribute('aria-current');
  });
  document.querySelectorAll('.cats a').forEach((link) => link.classList.toggle('on', link.dataset.route === (name === 'search' ? 'products' : name || 'home')));
  if (previousRouteHash !== hash) window.scrollTo(0, 0);
  previousRouteHash = hash;
  state.home = null;
  PAGES[name](my, args).catch((error) => {
    if (alive(my)) setView(empty('화면을 그리지 못했습니다', String(error.message || error)));
    reportError(`화면 ${name || 'home'}`, error);
  });
}

function accountView(account) {
  const details = account ? [
    account.name,
    account.email,
    new Intl.DateTimeFormat('ko-KR', { dateStyle: 'long' }).format(new Date(account.createdAt)),
  ] : [];
  return `<h1 class="page-title">내 정보</h1><section class="panel account-panel"><dl class="account-fields">
    ${['이름', '이메일', '가입일'].map((label, index) => `<div><dt>${label}</dt><dd>${account ? esc(details[index]) : '<div class="skeleton-line short"></div>'}</dd></div>`).join('')}
  </dl></section>`;
}

async function pageMe(my) {
  if (!needLoginPage()) return;
  setView(null);
  const result = await api('GET', '/api/v1/users/me');
  if (!alive(my)) return;
  if (result.status !== 200) {
    setView(empty('내 정보를 불러오지 못했습니다', errorText(result), '<button type="button" class="btn" data-do="reloadView">다시 시도</button>'));
    return;
  }
  setView(accountView(result.json));
}

// ---- 홈 ----

function card(item, { rank, move, flash } = {}) {
  const sold = item.soldOut === true;
  let arrow = '';
  if (move === 'new') arrow = '<span class="mv new">NEW</span>';
  else if (move > 0) arrow = `<span class="mv up">${icon('up')}${move}</span>`;
  else if (move < 0) arrow = `<span class="mv down">${icon('down')}${-move}</span>`;
  return `<a class="card${sold ? ' sold' : ''}${flash ? ' flash' : ''}" href="#/product/${item.productId}">${rank ? `<span class="rk">${rank}</span>` : ''}${thumb(item.name)}<div class="card-body"><p class="name">${esc(item.name)}</p><p class="price">${won(item.price)}</p><div class="card-status">${arrow}${sold ? '<span class="tag">품절</span>' : ''}</div></div></a>`;
}

function fetchExhibition(id, tag) {
  return api('GET', `/api/v1/display/exhibitions/${id}`, undefined, { ...guest, tag }).then((result) => {
    checkWatch('exhibition', result);
    return result;
  });
}

// 홈 배너로 보일 기획전: 입력 칸의 id 먼저, 없으면 1~6번을 차례로 찾는다(공개 아닌 것은 404). 확인하지 못했으면 undefined
async function loadExhibition(tag) {
  if (tag !== 'auto' && !$('exhibition-id').value) await demoSetup;
  const typed = Number($('exhibition-id').value);
  if (tag === 'auto' && !(typed > 0)) return undefined; // 자동 새로고침은 더듬어 찾지 않는다. 운영자 봇이 새로 연 기획전이 이 칸을 채운다
  const ids = (tag === 'auto' ? [typed] : [typed, 1, 2, 3, 4, 5, 6]).filter((id, at, all) => id > 0 && all.indexOf(id) === at);
  for (const id of ids) {
    const result = await fetchExhibition(id, tag);
    if (result.status === 200) {
      $('exhibition-id').value = id;
      return result.json;
    }
    if (result.status !== 404) return undefined;
  }
  return null;
}

async function fetchHome(tag, onPart) {
  const requests = {
    exhibition: loadExhibition(tag),
    popular: api('GET', '/api/v1/catalog/popular?limit=10', undefined, { ...guest, tag })
      .then((result) => result.status === 200 ? result.json?.items ?? [] : undefined),
    products: api('GET', '/api/v1/products?size=8', undefined, { ...guest, tag })
      .then((result) => result.status === 200 ? result.json?.items ?? [] : undefined),
  };
  return Object.fromEntries(await Promise.all(Object.entries(requests).map(async ([part, pending]) => {
    const value = await pending;
    onPart?.(part, value);
    return [part, value];
  })));
}

function paint(id, signature, html) {
  const holder = $(id);
  if (!holder || holder.dataset.sig === signature) return false;
  const previousStrip = holder.querySelector('.strip');
  const scroll = previousStrip?.scrollLeft;
  const focused = document.activeElement;
  const focusHref = focused?.matches('a[href]') && holder.contains(focused) ? focused.getAttribute('href') : null;
  holder.dataset.sig = signature;
  holder.innerHTML = html;
  holder.removeAttribute('aria-busy');
  const strip = holder.querySelector('.strip');
  if (strip && scroll) strip.scrollLeft = scroll;
  if (focusHref) [...holder.querySelectorAll('a[href]')].find((link) => link.getAttribute('href') === focusHref)?.focus({ preventScroll: true });
  return true;
}

// 바뀐 상품(새로 생김·품절 여부·가격)의 id
function changedIds(before, after) {
  const known = new Map(before.map((item) => [item.productId, item]));
  return new Set(after.filter((item) => {
    const old = known.get(item.productId);
    return !old || old.soldOut !== item.soldOut || old.price !== item.price;
  }).map((item) => item.productId));
}

// 확인하지 못한 것(undefined)은 이전 값을 그대로 쓰고, 바뀐 곳만 다시 그리며 바뀐 카드는 잠깐 강조한다. 새 값을 돌려준다
function paintHome(next, prev) {
  const data = {
    exhibition: next.exhibition === undefined ? prev?.exhibition ?? null : next.exhibition,
    popular: next.popular ?? prev?.popular ?? [],
    products: next.products ?? prev?.products ?? [],
  };
  const flash = prev ? 'flash' : '';
  const exhibition = data.exhibition;
  const soldOut = new Map(data.products.map((item) => [item.productId, item.soldOut]));

  if (Object.hasOwn(next, 'exhibition')) paint('home-banner', JSON.stringify([exhibition?.exhibitionId, exhibition?.title]), exhibition
    ? `<section class="hero ${flash}"><p class="eyebrow">기획전</p><h1>${esc(exhibition.title)}</h1><a class="btn" href="#/exhibitions/${exhibition.exhibitionId}">기획전 상품 보기</a></section>`
    : `<section class="hero"><h1>오늘의 상품을 만나 보세요</h1><a class="btn" href="#/products">상품 둘러보기</a></section>`);

  const productChanged = prev ? changedIds(prev.products, data.products) : new Set();

  const rank = new Map((prev?.popular ?? []).map((item) => [item.productId, item.rank]));
  const moves = new Map(data.popular.map((item) => [item.productId, !prev ? 0 : rank.has(item.productId) ? rank.get(item.productId) - item.rank : 'new']));
  if (Object.hasOwn(next, 'popular')) paint('home-popular', JSON.stringify([data.popular.map((item) => [item.productId, item.rank, item.name, item.price]), data.products.map((item) => [item.productId, item.soldOut])]),
    data.popular.length ? `<div class="block-head"><h2>지금 인기 있는 상품</h2><small>최근 판매 순위가 바뀌면 자동으로 갱신됩니다</small></div><div class="strip">${data.popular.map((item) => card({ ...item, soldOut: soldOut.get(item.productId) }, { rank: item.rank, move: moves.get(item.productId), flash: Boolean(moves.get(item.productId)) && prev })).join('')}</div>` : '');

  if (Object.hasOwn(next, 'products')) paint('home-all', JSON.stringify(data.products.map((item) => [item.productId, item.name, item.price, item.soldOut])),
    data.products.length ? `<div class="block-head"><h2>새로 들어온 상품</h2><a href="#/products">더 보기</a></div><div class="grid">${data.products.map((item) => card(item, { flash: productChanged.has(item.productId) })).join('')}</div>` : empty('아직 등록된 상품이 없습니다', '새 상품이 등록되면 이곳에서 볼 수 있어요.'));

  if (prev) announceChanges(prev, data, moves, productChanged);
  return data;
}

async function pageExhibition(my, [id]) {
  const exhibitionId = Number(id);
  if (!Number.isSafeInteger(exhibitionId) || exhibitionId <= 0) {
    setView(empty('기획전을 찾을 수 없습니다', '', '<a class="btn" href="#/">홈으로</a>'));
    return;
  }
  setView(null);
  const result = await fetchExhibition(exhibitionId);
  if (!alive(my)) return;
  if (result.status !== 200 || !result.json) {
    setView(empty('기획전을 불러오지 못했습니다', errorText(result), '<a class="btn" href="#/">홈으로</a>'));
    return;
  }
  const { title, sections = [] } = result.json;
  const groups = sections.filter((section) => section.items?.length);
  setView(`<section class="hero exhibition-hero"><p class="eyebrow">기획전</p><h1>${esc(title)}</h1></section>
    ${groups.length ? groups.map((section) => `<section class="block"><div class="block-head"><h2>${esc(section.title)}</h2></div><div class="grid">${section.items.map((item) => card(item)).join('')}</div></section>`).join('') : empty('아직 편성된 상품이 없습니다')}`);
}

// 화면에서 실제로 바뀐 것을 실시간 활동 피드에 알린다
function announceChanges(prev, data, moves, productChanged) {
  const names = new Map([...prev.products, ...data.products, ...data.popular].map((item) => [item.productId, item.name]));
  [...moves].filter(([, move]) => move === 'new' || move > 0).sort(([, a], [, b]) => (b === 'new' ? 99 : b) - (a === 'new' ? 99 : a)).slice(0, 2).forEach(([id, move]) => {
    const rank = data.popular.find((item) => item.productId === id).rank;
    feed(move === 'new' ? `'${names.get(id)}' 인기 순위 ${rank}위로 들어왔어요` : `'${names.get(id)}' 인기 순위가 ${rank}위로 올랐어요`);
  });
  const before = new Map(prev.products.map((item) => [item.productId, item.soldOut]));
  data.products.filter((item) => productChanged.has(item.productId) && before.has(item.productId) && before.get(item.productId) !== item.soldOut)
    .forEach((item) => feed(item.soldOut ? `'${item.name}' 품절됐어요` : `'${item.name}' 다시 살 수 있어요`));
}

async function pageHome(my) {
  const offer = '<div class="promo"><div><b>쿠폰 모음</b><p>지금 받을 수 있는 할인 혜택을 확인해 보세요.</p></div><a class="btn primary" href="#/coupons">쿠폰 둘러보기</a></div>';
  const placeholder = (count, layout) => `<div class="loading-delayed" aria-hidden="true"><div class="block-head"><div class="skeleton-line skeleton-heading"></div></div>${skeletonCards(count, layout)}</div>`;
  setView(`<div id="home-banner" aria-busy="true"><div class="hero skeleton-hero"><div class="skeleton-line loading-delayed"></div></div></div>
    ${offer}<section class="block" id="home-popular" aria-busy="true">${placeholder(4, 'strip')}</section>
    <section class="block" id="home-all" aria-busy="true">${placeholder(8, 'grid')}</section>`);
  const loaded = {};
  let displayed;
  await fetchHome(undefined, (part, value) => {
    if (!alive(my)) return;
    loaded[part] = value;
    displayed = paintHome(loaded, null);
  });
  if (alive(my)) state.home = displayed;
}

// 자동 새로고침: 홈에 있을 때만 다시 불러 바뀐 곳만 고쳐 그린다
let refreshing = false;
async function refreshHome() {
  const my = state.gen;
  if (refreshing || !state.home || document.hidden) return;
  refreshing = true;
  try {
    const data = await fetchHome('auto');
    if (alive(my) && state.home) state.home = paintHome(data, state.home);
  } finally {
    refreshing = false;
  }
}

// ---- 검색·상품 상세 ----

const BROWSE_CATEGORIES = ['의류', '패션잡화', '주방', '리빙', '문구', '여행'];
const LIST_PAGE_SIZE = 12;

async function fetchSearch(keyword, size = LIST_PAGE_SIZE, { category, cursor } = {}) {
  const query = new URLSearchParams({ size: String(size) });
  if (keyword) query.set('keyword', keyword);
  else query.set('sort', 'NEWEST');
  if (category) query.set('category', category);
  if (cursor) query.set('cursor', cursor);
  const result = await api('GET', `/api/v1/catalog/search?${query}`, undefined, guest);
  checkWatch('search', result);
  return result;
}

function pageProducts(my, [category = '']) {
  return pageSearch(my, ['', BROWSE_CATEGORIES.includes(category) ? category : '']);
}

async function pageSearch(my, [keyword = '', category = '']) {
  if (!BROWSE_CATEGORIES.includes(category)) category = '';
  $('search-q').value = keyword;
  const browsing = !keyword;
  const title = browsing ? '상품' : `‘${keyword}’ 검색 결과`;
  const filters = ['', ...BROWSE_CATEGORIES].map((name) => {
    const namePath = name ? `/${encodeURIComponent(name)}` : '';
    return `<a class="btn sm${name === category ? ' primary' : ''}" href="#/products${namePath}"${name === category ? ' aria-current="page"' : ''}>${esc(name || '전체')}</a>`;
  }).join('');
  if (!$('listing-content') || Boolean($('listing-filters')) !== browsing) {
    setView(`<div class="listing-heading"><h1 class="page-title" id="listing-title">${esc(title)}</h1><span class="listing-progress"><span id="listing-spinner" class="spin loading-delayed" role="status" aria-label="상품 불러오는 중" hidden></span></span></div>
      ${keyword ? '' : `<nav class="listing-filters" id="listing-filters" aria-label="상품 카테고리">${filters}</nav>`}
      <div id="listing-content"><div class="view-loading" aria-hidden="true">${skeletonCards(category ? 6 : LIST_PAGE_SIZE)}</div></div>`);
  } else {
    $('listing-title').textContent = title;
    $('listing-filters')?.querySelectorAll('a').forEach((link) => {
      const selected = link.hash === (category ? `#/products/${encodeURIComponent(category)}` : '#/products');
      link.classList.toggle('primary', selected);
      if (selected) link.setAttribute('aria-current', 'page'); else link.removeAttribute('aria-current');
    });
  }
  const listing = $('listing-content');
  listing.inert = true;
  listing.setAttribute('aria-busy', 'true');
  $('listing-spinner').hidden = Boolean(listing.querySelector('.view-loading'));
  const result = await fetchSearch(keyword, LIST_PAGE_SIZE, { category });
  if (!alive(my)) return;
  $('listing-spinner').hidden = true;
  listing.inert = false;
  listing.setAttribute('aria-busy', 'false');
  const items = result.json?.items ?? [];
  listing.innerHTML = `${result.status !== 200 ? empty(keyword ? '검색 결과를 불러오지 못했습니다' : '상품 목록을 불러오지 못했습니다', errorText(result))
      : `<div class="grid" id="listing-items">${items.map((item) => card(item)).join('')}</div>${items.length || result.json?.nextCursor ? '' : empty(keyword ? '검색 결과가 없습니다' : '등록된 상품이 없습니다', keyword ? '검색어를 바꿔 보세요.' : '다른 카테고리도 둘러보세요.')}`}
    <div class="listing-pages"${result.json?.nextCursor ? '' : ' hidden'}><button type="button" id="listing-more" class="btn button-progress">${buttonProgress('상품 더 보기')}</button></div>`;
  let cursor = result.json?.nextCursor;
  const button = $('listing-more');
  button.addEventListener('click', async () => {
    if (button.getAttribute('aria-disabled') === 'true') return;
    button.setAttribute('aria-disabled', 'true');
    button.setAttribute('aria-busy', 'true');
    try {
      const next = await fetchSearch(keyword, LIST_PAGE_SIZE, { category, cursor });
      if (!alive(my)) return;
      if (next.status !== 200) {
        if (next.json?.code === 'INVALID_CURSOR') {
          toast('목록이 바뀌었습니다. 첫 상품부터 다시 보여 드릴게요.');
          route();
        } else {
          toast(errorText(next), { kind: 'bad' });
        }
        return;
      }
      const grid = $('listing-items');
      const firstNew = grid.children.length;
      grid.insertAdjacentHTML('beforeend', next.json.items.map((item) => card(item)).join(''));
      if (document.activeElement === button) grid.children[firstNew]?.focus();
      cursor = next.json.nextCursor;
      if (!cursor) {
        button.closest('.listing-pages').hidden = true;
        if (!grid.children.length) grid.insertAdjacentHTML('afterend', empty('표시할 상품이 없습니다'));
      }
    } finally {
      button.removeAttribute('aria-disabled');
      button.removeAttribute('aria-busy');
    }
  });
}

const skuLabel = (sku) => [sku.firstOptionValue, sku.secondOptionValue].filter(Boolean).join(' / ') || '기본';

async function pageProduct(my, [id]) {
  const previousChoice = loginProductChoice?.hash === location.hash ? loginProductChoice : null;
  loginProductChoice = null;
  state.productId = Number(id);
  setView(null);
  const result = await api('GET', `/api/v1/products/${Number(id)}`);
  if (!alive(my)) return;
  const product = result.json;
  if (result.status !== 200 || !product) { setView(empty('상품을 찾을 수 없습니다', errorText(result), '<a class="btn" href="#/">홈으로</a>')); return; }
  const skus = product.skus ?? [];
  const restored = skus.find((sku) => String(sku.skuId) === previousChoice?.skuId && !sku.soldOut);
  const first = restored ?? skus.find((sku) => !sku.soldOut);
  const optionNames = product.optionNames ?? [];
  const skuGroups = new Map();
  for (const sku of skus) {
    const value = sku.firstOptionValue;
    if (!skuGroups.has(value)) skuGroups.set(value, []);
    skuGroups.get(value).push(sku);
  }
  const firstValue = (first ?? skus[0])?.firstOptionValue;
  const optionSlots = optionNames.length === 2 ? Math.max(0, ...[...skuGroups.values()].map((group) => group.length)) : skus.length;
  setView(`<div class="pdp">${thumb(product.name, 'big')}<div>
    <p class="crumb">${esc(product.category)}</p><h1>${esc(product.name)}</h1>
    <p class="price" id="pdp-price">${won(first?.price ?? product.price)}</p>
    ${optionNames.length === 2 ? `<fieldset><legend>${esc(optionNames[0])}</legend><div class="opts sku-choices" id="pdp-first">
      ${[...skuGroups].map(([value, group]) => {
        const prices = group.filter((sku) => !sku.soldOut).map((sku) => sku.price);
        const minPrice = Math.min(...prices);
        const range = prices.some((price) => price !== minPrice);
        return `<label class="opt"><input type="radio" name="first-option" value="${esc(value)}"${value === firstValue ? ' checked' : ''}><span><b class="opt-name">${esc(value)}</b><small>${prices.length ? won(minPrice) + (range ? '부터' : '') : '품절'}</small></span></label>`;
      }).join('')}
    </div></fieldset>` : ''}
    <fieldset${optionNames.length ? '' : ' hidden'}><legend>${esc(optionNames.at(-1) ?? '옵션')}</legend><div class="opts sku-choices" id="pdp-skus"></div></fieldset>
    <fieldset><legend>수량</legend><div class="qty"><button type="button" data-do="pdpQty" data-delta="-1" aria-label="수량 줄이기">−</button><input id="pdp-qty" type="number" value="1" min="1" max="99" aria-label="수량"><button type="button" data-do="pdpQty" data-delta="1" aria-label="수량 늘리기">+</button></div></fieldset>
    <div class="total-row"><span>총 상품금액</span><b id="pdp-total">-</b></div>
    <button class="btn primary lg block button-progress" id="pdp-add" data-do="cartAdd">${buttonProgress('장바구니 담기')}</button>
  </div></div>`);
  const renderChoices = (value, preferredSize) => {
    const choices = optionNames.length === 2 ? skuGroups.get(value) ?? [] : skus;
    const available = choices.filter((sku) => !sku.soldOut);
    const selected = available.find((sku) => sku.secondOptionValue === preferredSize) ?? available[0];
    $('pdp-skus').innerHTML = choices.map((sku) => `<label class="opt${sku.soldOut ? ' off' : ''}"><input type="radio" name="sku" value="${sku.skuId}" data-price="${sku.price}" data-size="${esc(sku.secondOptionValue)}"${sku.soldOut ? ' disabled' : ''}${sku === selected ? ' checked' : ''}><span><b class="opt-name">${esc(optionNames.length === 2 ? sku.secondOptionValue : skuLabel(sku))}</b><small>${won(sku.price)}</small><small class="sku-option-state">${sku.soldOut ? '품절' : ''}</small></span></label>`).join('')
      + '<span class="sku-choice-gap" aria-hidden="true"></span>'.repeat(optionSlots - choices.length);
    updatePdp();
  };
  if (restored) $('pdp-qty').value = previousChoice.quantity;
  renderChoices(firstValue, restored?.secondOptionValue);
  $('pdp-first')?.addEventListener('change', (event) => {
    renderChoices(event.target.value, document.querySelector('input[name=sku]:checked')?.dataset.size);
  });
}

function updatePdp() {
  const sku = document.querySelector('input[name=sku]:checked');
  const addButton = $('pdp-add');
  addButton.disabled = !sku || addButton.getAttribute('aria-busy') === 'true';
  addButton.querySelector('.button-label').textContent = sku ? '장바구니 담기' : '품절';
  if (!sku) {
    const first = document.querySelector('input[name=sku]');
    $('pdp-price').textContent = first ? won(first.dataset.price) : '품절';
    $('pdp-total').textContent = '–';
    return;
  }
  const quantity = Math.max(1, Number($('pdp-qty').value) || 1);
  $('pdp-price').textContent = won(sku.dataset.price);
  $('pdp-total').textContent = won(Number(sku.dataset.price) * quantity);
}

// ---- 상품 관리 ----

async function pageAdmin(my, [id, before, filter]) {
  setView(null);
  if (id && id !== 'list') {
    const result = await opsApi('GET', `/api/v1/products/${Number(id)}/skus`);
    if (!alive(my)) return;
    if (result.status !== 200) {
      setView(empty('상품을 불러오지 못했습니다', errorText(result), '<a class="btn" href="#/admin">상품 관리로</a>'));
      return;
    }
    renderAdminProduct(result.json);
    return;
  }
  const selectedStatus = ['ON_SALE', 'SUSPENDED'].includes(filter) ? filter : '';
  const cursor = before && before !== 'first' ? Number(before) : null;
  const params = new URLSearchParams({ size: '20' });
  if (selectedStatus) params.set('status', selectedStatus);
  if (cursor) params.set('before', String(cursor));
  const listLink = (next, status) => status || next ? `#/admin/list/${next || 'first'}${status ? `/${status}` : ''}` : '#/admin';
  const result = await opsApi('GET', `/api/v1/admin/products?${params}`);
  if (!alive(my)) return;
  if (result.status !== 200) {
    setView(empty('상품 목록을 불러오지 못했습니다', errorText(result), '<a class="btn" href="#/admin">다시 열기</a>'));
    return;
  }
  const { items, nextBefore } = result.json;
  setView(`<h1 class="page-title">상품 관리</h1>
    <form class="panel admin-fields" data-admin-form="open">
      <label>상품 번호<input name="productId" type="number" min="1" step="1" required></label>
      <button class="btn">상품 열기</button>
    </form>
    <section class="panel admin-section"><h2 class="section-title">상품 목록</h2>
      <nav class="actions-row" aria-label="상품 판매 상태">
        ${[['', '전체'], ['ON_SALE', '판매 중'], ['SUSPENDED', '판매 중지']].map(([status, label]) =>
          `<a class="btn${status === selectedStatus ? ' primary' : ''}" href="${listLink(null, status)}"${status === selectedStatus ? ' aria-current="page"' : ''}>${label}</a>`
        ).join('')}
      </nav>
      ${items.length ? `<ul class="admin-list">${items.map((product) =>
        `<li><a href="#/admin/${product.productId}">${esc(product.name)}</a><span class="sub">#${product.productId} · ${won(product.price)} · ${esc(SKU_STATUS[product.status])}</span></li>`
      ).join('')}</ul>` : '<p class="sub">표시할 상품이 없습니다.</p>'}
      <div class="actions-row">${cursor ? `<a class="btn" href="${listLink(null, selectedStatus)}">처음으로</a>` : ''}${nextBefore ? `<a class="btn" href="${listLink(nextBefore, selectedStatus)}">다음 상품</a>` : ''}</div>
    </section>
    <details class="panel admin-section"><summary>기본 SKU 상품 등록</summary>
      <form class="admin-fields" data-admin-form="create">
        <label>상품명<input name="name" maxlength="100" required></label>
        <label>판매가(원)<input name="price" type="number" min="1" max="100000000" step="1" required></label>
        <label>판매 가능 수량<input name="stock" type="number" min="0" max="10000000" step="1" required></label>
        <button class="btn primary">등록</button>
      </form>
      <p class="sub" role="status"></p>
    </details>`);
}

function renderAdminProduct(product) {
  setView(`<p class="sub"><a href="#/admin">상품 관리</a> / 상품 #${product.productId}</p>
    <h1 class="page-title">${esc(product.name)}</h1>
    <p class="sub">${esc(product.category)} · ${esc(SKU_STATUS[product.status] ?? product.status)} · 버전 ${product.version}</p>
    <div class="actions-row">
      <a class="btn" href="#/product/${product.productId}">쇼핑 화면에서 보기</a>
      <form data-admin-form="product-status" data-product="${product.productId}" data-version="${product.version}" data-status="${product.status === 'SUSPENDED' ? 'ON_SALE' : 'SUSPENDED'}">
        <button class="btn">${product.status === 'SUSPENDED' ? '상품 판매 재개' : '상품 판매 중지'}</button>
      </form>
    </div>
    <div id="admin-skus">${product.skus.map((sku) => {
      const deleted = sku.status === 'DELETED';
      return `<section class="panel admin-section">
        <h2 class="section-title">${esc(skuLabel(sku))} <small class="sub">SKU #${sku.skuId}</small></h2>
        ${deleted ? '<p class="sub">삭제됨</p>' : `<form class="admin-fields" data-admin-form="sku" data-product="${product.productId}" data-sku="${sku.skuId}" data-version="${product.version}">
          <label>판매가(원)<input name="price" type="number" min="1" max="100000000" step="1" value="${sku.price}" required></label>
          <label>판매 가능 수량<input name="stock" type="number" min="0" max="10000000" step="1" value="${sku.stock}" required></label>
          <label>판매 상태<select name="status">
            <option value="ON_SALE"${sku.status === 'ON_SALE' ? ' selected' : ''}>판매 중</option>
            <option value="SUSPENDED"${sku.status === 'SUSPENDED' ? ' selected' : ''}>판매 중지</option>
          </select></label>
          <button class="btn primary">저장</button>
        </form>`}
      </section>`;
    }).join('')}</div>
    <p id="admin-result" class="sub admin-section" role="status"></p>`);
}

view.addEventListener('submit', async (event) => {
  const form = event.target.closest('[data-admin-form]');
  if (!form) return;
  event.preventDefault();
  const kind = form.dataset.adminForm;
  if (kind === 'open') {
    location.hash = `#/admin/${form.elements.productId.valueAsNumber}`;
    return;
  }
  if (view.querySelector('[data-admin-form][aria-busy="true"]')) return;

  const my = state.gen;
  const { price, stock: stockInput, status } = form.elements;
  let result;
  form.setAttribute('aria-busy', 'true');
  form.querySelector('button').disabled = true;
  try {
    if (kind === 'create') {
      const name = form.elements.name.value.trim();
      if (!name) { form.parentElement.querySelector('[role=status]').textContent = '상품명을 입력해 주세요.'; return; }
      result = await opsApi('POST', '/api/v1/products', { name, price: price.valueAsNumber, stock: stockInput.valueAsNumber });
      if (!alive(my)) return;
      if (result.status === 200 && result.json?.productId) {
        location.hash = `#/admin/${result.json.productId}`;
      } else {
        form.parentElement.querySelector('[role=status]').textContent = errorText(result);
      }
      return;
    }

    const { product, sku, version } = form.dataset;
    const isProduct = kind === 'product-status';
    const change = isProduct ? { status: form.dataset.status } : {};
    if (!isProduct) {
      if (price.valueAsNumber !== Number(price.defaultValue)) change.price = price.valueAsNumber;
      if (stockInput.valueAsNumber !== Number(stockInput.defaultValue)) change.stock = stockInput.valueAsNumber;
      if (!status.selectedOptions[0].defaultSelected) change.status = status.value;
    }
    const resultLabel = $('admin-result');
    if (!Object.keys(change).length) { resultLabel.textContent = '변경한 값이 없습니다.'; return; }

    const path = isProduct ? `/api/v1/products/${product}` : `/api/v1/products/${product}/skus/${sku}`;
    result = await opsApi('PATCH', path, { ...change, expectedVersion: Number(version) });
    if (!alive(my)) return;
    if (result.status === 200) {
      const otherDrafts = new Map([...view.querySelectorAll('[data-admin-form=sku]')]
        .filter((candidate) => candidate !== form)
        .map((candidate) => [candidate.dataset.sku, [...candidate.elements].filter((control) => (
          control instanceof HTMLInputElement ? control.value !== control.defaultValue
            : control instanceof HTMLSelectElement && !control.selectedOptions[0].defaultSelected
        )).map((control) => [control.name, control.value])]));
      renderAdminProduct(result.json);
      for (const candidate of view.querySelectorAll('[data-admin-form=sku]')) {
        for (const [name, value] of otherDrafts.get(candidate.dataset.sku) ?? []) candidate.elements[name].value = value;
      }
      $('admin-result').textContent = '저장했습니다.';
      toast(isProduct ? '상품 판매 상태를 저장했습니다.' : 'SKU를 저장했습니다.');
      if (stock.productId === Number(product)) await readStock('상품 관리에서 저장');
    } else if (result.json?.code === 'PRODUCT_VERSION_CONFLICT') {
      resultLabel.innerHTML = '다른 변경이 먼저 저장됐습니다. <button class="btn" type="button" data-do="adminReload">최신 값 다시 읽기</button>';
      toast('다른 변경이 먼저 저장됐습니다.', { kind: 'bad' });
    } else {
      resultLabel.textContent = errorText(result);
      toast(errorText(result), { kind: 'bad' });
    }
  } finally {
    form.removeAttribute('aria-busy');
    form.querySelector('button').disabled = false;
  }
});

// ---- 장바구니 ----

async function pageCart(my) {
  if (!needLoginPage()) return;
  setView(null);
  const result = await api('GET', '/api/v1/cart');
  if (!alive(my)) return;
  if (result.status !== 200 || !Array.isArray(result.json)) { setView(empty('장바구니를 불러오지 못했습니다', errorText(result))); return; }
  const lines = result.json;
  state.cartCount = lines.length;
  renderBadges();
  if (!lines.length) { setView(empty('장바구니가 비어 있습니다', '마음에 드는 상품을 담아 보세요.', '<a class="btn primary" href="#/">쇼핑하러 가기</a>')); return; }
  setView(`<h1 class="page-title">장바구니</h1><div class="cols"><section class="panel">${lines.map((line) => `<div class="line${line.purchasable ? '' : ' off'}">
    <input type="checkbox" class="cart-pick" value="${line.skuId}" data-amount="${line.price * line.quantity}" aria-label="${esc([line.name, line.optionSummary].filter(Boolean).join(' · '))} 선택"${line.purchasable && !state.unpicked.has(line.skuId) ? ' checked' : ''}${line.purchasable ? '' : ' disabled'}>
    ${thumb(line.name, 'sm')}
    <div><a class="name" href="#/product/${line.productId}">${esc(line.name)}</a><p class="sub">${[line.optionSummary, won(line.price)].filter(Boolean).map(esc).join(' · ')}</p>${line.purchasable ? '' : `<span class="badge bad">${esc(UNAVAILABLE[line.unavailableReason] ?? '구매 불가')}</span>`}</div>
    <div class="qty"><button type="button" data-do="cartQty" data-sku="${line.skuId}" data-qty="${line.quantity}" data-delta="-1" aria-label="수량 줄이기"${line.quantity <= 1 ? ' disabled' : ''}>−</button><input value="${line.quantity}" readonly aria-label="수량"><button type="button" data-do="cartQty" data-sku="${line.skuId}" data-qty="${line.quantity}" data-delta="1" aria-label="수량 늘리기">+</button></div>
    <b class="line-amount">${won(line.price * line.quantity)}</b>
    <button class="icon-btn" data-do="cartRemove" data-sku="${line.skuId}" aria-label="${esc(line.name)} 빼기">${icon('x')}</button>
  </div>`).join('')}</section>
  <aside class="summary"><h2>주문 예상 금액</h2><div class="sum-row"><span>선택한 상품</span><span><b id="cart-picked">0</b>개</span></div><div class="sum-row total"><span>상품금액</span><b id="cart-sum">0원</b></div><button class="btn primary lg block button-progress" id="cart-buy" data-do="checkoutCreate">${buttonProgress('구매하기')}</button></aside></div>`);
  updateCartSummary();
}

function updateCartSummary() {
  const picked = [...document.querySelectorAll('.cart-pick:checked')];
  $('cart-picked').textContent = picked.length;
  $('cart-sum').textContent = won(picked.reduce((sum, box) => sum + Number(box.dataset.amount), 0));
  const button = $('cart-buy');
  button.disabled = picked.length === 0 || button.getAttribute('aria-busy') === 'true';
}

// ---- 주문서(체크아웃) ----

async function pageCheckout(my, [id]) {
  if (!needLoginPage()) return;
  setView(null);
  const result = await api('GET', `/api/v1/checkouts/${Number(id)}`);
  if (!alive(my)) return;
  if (result.status !== 200 || !result.json?.checkoutId) { setView(empty('주문서를 불러오지 못했습니다', errorText(result), '<a class="btn" href="#/cart">장바구니로</a>')); return; }
  state.checkout = result.json;
  renderCheckout();
}

function renderCheckout() {
  const sheet = state.checkout;
  const remaining = Date.parse(sheet.expiresAt) - Date.now();
  const open = sheet.status === 'OPEN' && remaining > 0;
  clearTimeout(checkoutExpiryTimer);
  if (open) checkoutExpiryTimer = setTimeout(() => {
    if (state.checkout === sheet && location.hash === `#/checkout/${sheet.checkoutId}`) renderCheckout();
  }, remaining + 1);
  const payable = open && !sheet.priceChanged && sheet.purchasable && sheet.items.length > 0;
  let notice = '';
  if (sheet.status === 'ORDERED') notice = `<div class="notice">이미 주문한 주문서입니다. ${sheet.orderId ? `<a href="#/orders/${sheet.orderId}">주문 상세 보기</a>` : ''}</div>`;
  else if (!open) notice = '<div class="notice">주문서가 만료되었습니다. <a href="#/cart">장바구니로 돌아가 다시 구매하기</a>를 눌러 주세요.</div>';
  else if (sheet.priceChanged) notice = '<div class="notice">가격이 바뀐 상품이 있습니다. <a href="#/cart">장바구니로 돌아가 다시 구매하기</a>를 눌러 주세요.</div>';
  else if (!sheet.purchasable) notice = '<div class="notice">지금 살 수 없는 상품이 있습니다. <a href="#/cart">장바구니에서 재고를 확인해 주세요.</a></div>';
  const coupons = sheet.coupons ?? [];
  const missingSelection = sheet.selectedUserCouponId != null && !coupons.some((coupon) => coupon.userCouponId === sheet.selectedUserCouponId);
  setView(`<a class="checkout-back" href="#/cart">← 장바구니</a><h1 class="page-title">주문서</h1>${notice}<div class="cols"><div>
    <section class="panel"><h2 class="section-title">주문 상품 ${sheet.items.length}건</h2>${sheet.items.map((item) => `<div class="item-row">${thumb(item.name, 'sm')}<div><p class="name">${esc(item.name)}</p><p class="sub">${[item.optionSummary, `${won(item.unitPrice)} × ${item.quantity}`].filter(Boolean).map(esc).join(' · ')}${item.priceChanged ? ` · <b>지금 가격 ${won(item.currentUnitPrice)}</b>` : ''}</p>${item.purchasable ? '' : '<span class="badge bad">구매 불가</span>'}</div><b>${won(item.lineAmount)}</b></div>`).join('')}</section>
    <section class="panel" style="margin-top:16px"><h2 class="section-title">쿠폰</h2>
      ${sheet.couponsAvailable ? '' : '<p class="sub">쿠폰 목록을 불러오지 못했습니다.</p>'}
      ${missingSelection ? `<p class="sub">저장된 쿠폰 #${sheet.selectedUserCouponId} · 할인 ${won(sheet.discountAmount)}</p>` : ''}
      <label class="coupon-opt"><input type="radio" name="coupon" value=""${sheet.selectedUserCouponId == null ? ' checked' : ''}${open ? '' : ' disabled'}>쿠폰 사용 안 함</label>
      ${coupons.map((coupon) => `<label class="coupon-opt"><input type="radio" name="coupon" value="${coupon.userCouponId}"${sheet.selectedUserCouponId === coupon.userCouponId ? ' checked' : ''}${open ? '' : ' disabled'}><span>${esc(coupon.name)}<small class="sub"> · 쿠폰 ${coupon.userCouponId}</small></span><b>-${won(coupon.discountAmount)}</b></label>`).join('')}
      ${coupons.length || !sheet.couponsAvailable ? '' : '<p class="sub">지금 쓸 수 있는 쿠폰이 없습니다.</p>'}
      <div class="actions-row"><button class="btn" data-do="couponIssue"${open ? '' : ' disabled'}>쿠폰 받기</button></div>
    </section></div>
    <aside class="summary"><h2>결제 금액</h2>
      <div class="sum-row"><span>상품금액</span><span>${won(sheet.totalAmount)}</span></div>
      <div class="sum-row"><span>쿠폰 할인</span><span>${sheet.discountAmount ? `-${won(sheet.discountAmount)}` : '0원'}</span></div>
      <div class="sum-row total"><span>최종 결제금액</span><b>${won(sheet.payAmount)}</b></div>
      <button class="btn primary lg block button-progress" data-do="checkoutPay"${payable ? '' : ' disabled'}>${buttonProgress('결제하기')}</button>
    </aside></div>`);
}

function goPayment(payment) {
  state.payment = payment;
  state.result = null;
  location.hash = '#/pay';
}

async function prepareOrderPayment(orderId, userCouponId, payment = {}) {
  const my = state.gen;
  const result = await api('POST', `/api/v1/orders/${orderId}/payments/prepare`, { userCouponId });
  if (!alive(my)) return;
  if (result.status === 200 && result.json?.attemptId && Number.isFinite(result.json.amount)) {
    goPayment({ ...payment, orderId, attemptId: result.json.attemptId, amount: result.json.amount });
    return;
  }
  toast(errorText(result), { kind: 'bad' });
}

// ---- 가짜 PG 결제창 → 결과 ----

const orderName = () => { const items = state.checkout?.items ?? []; return items.length ? `${items[0].name}${items.length > 1 ? ` 외 ${items.length - 1}건` : ''}` : `주문 ${state.payment.orderId}`; };

function pagePg() {
  const pay = state.payment;
  if (!pay?.attemptId) { location.hash = '#/orders'; return Promise.resolve(); }
  setView(`<div class="pg" id="pg"><div class="pg-head"><strong>카드 결제</strong><small>테스트 결제 · 실제 청구 없음</small></div><div class="pg-body" id="pg-body">
    <p class="sub">결제 금액</p><p class="pg-amount">${won(pay.amount)}</p>
    <dl><dt>상점</dt><dd>commerce</dd><dt>상품</dt><dd>${esc(orderName())}</dd><dt>주문번호</dt><dd>${pay.orderId}</dd></dl>
    <div class="fake-card"><small>테스트 카드</small>4111 ···· ···· 1111<small>일시불</small></div>
    <button class="btn primary lg block" data-do="pgPay">${won(pay.amount)} 결제</button>
    <div class="actions-row">${pay.checkoutId ? `<a class="btn ghost block" href="#/cart">장바구니로 돌아가기</a>` : `<a class="btn ghost block" href="#/orders/${pay.orderId}">주문 상세로 돌아가기</a>`}</div>
  </div></div>`);
  return Promise.resolve();
}

function setSteps(labels, current) {
  const body = $('pg-body');
  if (!body.style.minHeight) body.style.minHeight = `${body.getBoundingClientRect().height}px`;
  body.setAttribute('aria-busy', 'true');
  body.innerHTML = `<p class="sub">${esc(orderName())}</p><p class="pg-amount">${won(state.payment.amount)}</p><ol class="steps">${labels.map((label, at) => `<li class="${at < current ? 'done' : at === current ? 'run' : ''}"><span class="mark">${at < current ? icon('check') : at === current ? '<span class="spin"></span>' : ''}</span>${esc(label)}</li>`).join('')}</ol>`;
}

async function pgPay() {
  const pay = state.payment;
  const my = state.gen;
  const token = state.token;
  const inPayment = () => alive(my) && state.payment === pay && state.token === token;
  const steps = ['카드 인증', '결제 승인 요청', '결과 확인'];
  setSteps(steps, 0);
  const before = await refreshNotifications();
  if (!inPayment()) return;
  const known = Array.isArray(before?.json) ? before.json.length : state.notifTotal;
  const authenticated = await api('POST', '/dev/toss/authenticate', { orderId: pay.attemptId, amount: pay.amount });
  if (!inPayment()) return;
  if (!authenticated.json?.paymentKey) {
    state.result = { kind: 'error', text: `카드 인증을 못 받았습니다(${brief(authenticated)})` };
    location.hash = '#/result';
    return;
  }
  setSteps(steps, 1);
  const fault = document.querySelector('input[name=pg-outcome]:checked').value;
  const result = await pgLock(async () => {
    if (!inPayment()) return null;
    if (fault) { // 왜: 가짜 PG는 다음 승인 한 번에만 이 결과를 쓰므로 승인 요청 바로 앞에서 건다
      const injected = await api('POST', '/dev/toss/faults', { fault });
      if (injected.status !== 200) return { injected };
    }
    return api('POST', `/api/v1/orders/${pay.orderId}/payments/confirm`, { paymentKey: authenticated.json.paymentKey, paymentAttemptId: pay.attemptId, amount: pay.amount }, { token });
  });
  if (!result || state.token !== token) return;
  if (!inPayment()) {
    if (result.status === 200 || result.status === 202) toast('주문 내역에서 결제 상태를 확인할 수 있습니다.', { href: `#/orders/${pay.orderId}`, label: '주문 상세 보기' });
    return;
  }
  if (result.injected) {
    state.result = { kind: 'error', text: `결제 결과를 못 걸었습니다(${brief(result.injected)})` };
  } else {
    const kind = result.status === 200 ? 'paid' : result.status === 202 ? 'unknown' : result.status === 402 ? 'declined' : 'error';
    state.result = { kind, text: errorText(result) };
    pollNotifications(known, '결제 알림이 도착').catch((error) => reportError('알림 확인', error));
  }
  location.hash = '#/result';
}

function pageResult(my) {
  if (!state.payment || !state.result) { location.hash = '#/orders'; return Promise.resolve(); }
  paintResult();
  refreshCart().catch((error) => reportError('장바구니 개수', error));
  if (state.result.kind === 'unknown') watchOrder(my).catch((error) => reportError('주문 확인', error));
  return Promise.resolve();
}

function paintResult() {
  const { kind, text } = state.result;
  const pay = state.payment;
  const rows = `<dl><dt>주문번호</dt><dd>${pay.orderId}</dd><dt>결제 금액</dt><dd>${won(pay.amount)}</dd><dt>결제 수단</dt><dd>테스트 카드</dd></dl>`;
  const parts = {
    paid: ['ok', 'check', '결제가 완료되었습니다', '주문을 접수했습니다. 주문 내역에서 확인하고 취소할 수 있습니다.', `<a class="btn primary" href="#/orders/${pay.orderId}">주문 상세 보기</a><a class="btn" href="#/">쇼핑 계속하기</a>`],
    declined: ['bad', 'x', '카드 결제가 거절되었습니다', '카드사가 승인을 거절했습니다. 다시 결제하거나 주문 내역에서 확인해 주세요.', `<button class="btn primary" data-do="retryPay">다시 결제하기</button><a class="btn" href="#/orders/${pay.orderId}">주문 상세 보기</a>`],
    unknown: ['warn', 'clock', '결제 결과를 확인하는 중입니다', '카드 승인 여부를 확인 중입니다. 진행 상태는 주문 내역에서 볼 수 있습니다.', `<a class="btn" href="#/orders/${pay.orderId}">주문 상세 보기</a>`],
    error: ['bad', 'alert', '결제에 실패했습니다', text, `<a class="btn primary" href="#/orders/${pay.orderId}">주문 상세 보기</a><a class="btn" href="#/cart">장바구니로</a>`],
  }[kind];
  setView(`<section class="panel result"><div class="mark ${parts[0]}">${icon(parts[1])}</div><h1>${parts[2]}</h1><p class="desc">${esc(parts[3])}</p>${kind === 'error' && !pay.orderId ? '' : rows}<div class="row">${parts[4]}</div></section>`);
}

// 결과 불명(202): 대사가 PG에 물어 확정할 때까지 주문을 조회한다
async function watchOrder(my) {
  const orderId = state.payment.orderId;
  for (let round = 0; round < 40; round++) {
    await sleep(1500);
    if (!alive(my)) return;
    const result = await api('GET', `/api/v1/orders/${orderId}`);
    if (!alive(my)) return;
    const status = result.json?.status;
    if (status === 'PAID') { state.result = { kind: 'paid', text: '' }; break; }
    if (status === 'CANCELED' || status === 'EXPIRED') { state.result = { kind: 'error', text: `주문이 ${ORDER_STATUS[status][0]} 상태가 되었습니다` }; break; }
  }
  if (alive(my)) paintResult();
}

// ---- 주문 내역·상세·취소 ----

async function pageOrders(my, [id]) {
  if (!needLoginPage()) return;
  if (id) return pageOrder(my, Number(id));
  setView(null);
  const result = await api('GET', '/api/v1/orders?size=50');
  if (!alive(my)) return;
  if (result.status !== 200) { setView(empty('주문 내역을 불러오지 못했습니다', errorText(result))); return; }
  const orders = result.json?.items ?? [];
  setView(`<h1 class="page-title">주문 내역</h1>${orders.length ? orders.map((order) => {
    const [label, kind] = ORDER_STATUS[order.status] ?? [order.status, ''];
    return `<a class="order-card" href="#/orders/${order.orderId}">${thumb(order.representativeName, 'sm')}<div class="grow"><p class="name">${esc(order.representativeName)}${order.itemCount > 1 ? ` 외 ${order.itemCount - 1}건` : ''}</p><p class="sub">주문번호 ${order.orderId} · ${esc(String(order.createdAt).slice(0, 16).replace('T', ' '))}</p></div><div><span class="badge ${kind}">${label}</span><p><b>${won(order.paidAmount || order.totalAmount)}</b></p>${order.canceledUnitCount ? `<p class="sub">${order.canceledUnitCount}개 취소 · 환불 ${won(order.canceledAmount)}</p>` : ''}</div></a>`;
  }).join('') : empty('주문 내역이 없습니다', '첫 주문을 해 보세요.', '<a class="btn primary" href="#/">쇼핑하러 가기</a>')}`);
}

const readyAttempt = (order) => (order.attempts ?? []).find((attempt) => attempt.status === 'READY');
// 결제 전에는 쿠폰 할인이 준비된 결제 시도 금액에만 들어 있으므로 그 차이를 「결제 때 적용」으로 보여 준다
function orderSums(order) {
  const ready = order.status === 'PENDING' ? readyAttempt(order) : null;
  const discount = order.discountAmount || (ready ? order.totalAmount - ready.amount : 0);
  const pay = ready ? ready.amount : order.paidAmount;
  return `<div class="sum-row"><span>쿠폰 할인${ready && discount ? '(결제 때 적용)' : ''}</span><span>${discount ? `-${won(discount)}` : '0원'}</span></div><div class="sum-row total"><span>${order.status === 'PENDING' ? '결제할 금액' : '결제 금액'}</span><b>${won(pay)}</b></div>`;
}

// 결제 대기 주문: 결제를 이어 가거나, 두면 결제 시한(15분)에 자동 만료되어 재고가 돌아간다는 것을 보여 준다
function pendingActions(order) {
  if (order.status === 'PAYING') return '<div class="notice" style="margin-top:12px">결제 승인 결과를 확인하는 중입니다. 확정되면 이 화면에 반영됩니다.</div>';
  if (order.status !== 'PENDING') return '<p class="sub" style="margin-top:12px">취소할 수 있는 상태가 아닙니다.</p>';
  return `<div class="notice" style="margin-top:12px">아직 결제하지 않은 주문입니다. 결제하지 않으면 결제 시한(주문 후 15분)이 지나 자동으로 취소되고 재고가 돌아갑니다.</div><div class="actions-row"><button class="btn primary" data-do="resumePay">결제 계속하기</button></div>`;
}

async function pageOrder(my, id) {
  setView(null);
  const result = await api('GET', `/api/v1/orders/${id}`);
  if (!alive(my)) return;
  const order = result.json;
  if (result.status !== 200 || !order) { setView(empty('주문을 찾을 수 없습니다', errorText(result), '<a class="btn" href="#/orders">주문 내역으로</a>')); return; }
  state.order = order;
  const [label, kind] = ORDER_STATUS[order.status] ?? [order.status, ''];
  const cancelable = order.status === 'PAID';
  const left = (item) => order.units.filter((unit) => unit.itemId === item.itemId && !unit.canceled).length;
  setView(`<p class="sub"><a href="#/orders">주문 내역</a> / 주문번호 ${order.orderId}</p><h1 class="page-title">주문 상세 <span class="badge ${kind}">${label}</span></h1>
    <section class="panel"><div class="table-scroll order-products" role="region" aria-label="주문 상품" tabindex="0"><table class="tbl"><thead><tr><th scope="col">상품</th><th scope="col" class="num">단가</th><th scope="col" class="num">구매</th><th scope="col" class="num">취소됨</th>${cancelable ? '<th scope="col" class="num">취소할 수량</th>' : ''}</tr></thead><tbody>
    ${order.items.map((item) => `<tr><td><b>${esc(item.productName)}</b><br><span class="sub">${esc(item.optionSummary)}</span></td><td class="num">${won(item.unitPrice)}</td><td class="num">${item.quantity}</td><td class="num">${item.quantity - left(item)}</td>${cancelable ? `<td class="num"><input class="cancel-qty" type="number" min="0" max="${left(item)}" value="0" data-item="${item.itemId}" aria-label="${esc(item.productName)} 취소할 수량"${left(item) ? '' : ' disabled'}></td>` : ''}</tr>`).join('')}
    </tbody></table></div>
    <div class="sum-row"><span>상품금액</span><span>${won(order.totalAmount)}</span></div>${orderSums(order)}
    ${cancelable ? '<div class="actions-row"><button class="btn" data-do="cancelAsk" data-mode="part">선택한 수량 취소</button><button class="btn" data-do="cancelAsk" data-mode="all">전체 취소</button></div><div id="cancel-confirm" class="confirm-bar" hidden></div>' : pendingActions(order)}
    </section>
    <section class="panel order-payment"><h2 class="section-title" id="order-payment-title">결제 내역</h2>${(order.attempts ?? []).length ? `<div class="table-scroll" role="region" aria-labelledby="order-payment-title" tabindex="0"><table class="tbl"><tbody>${order.attempts.map((attempt) => `<tr><td>카드 결제</td><td>${esc(ATTEMPT_STATUS[attempt.status] ?? attempt.status)}</td><td class="num">${attempt.amount == null ? '-' : won(attempt.amount)}</td></tr>`).join('')}</tbody></table></div>` : '<p class="sub">결제 시도가 없습니다.</p>'}</section>`);
}

// 취소 요청마다 Idempotency-Key를 새로 만든다. 응답을 못 받은(연결 실패·5xx) 요청을 다시 누를 때만 같은 키·같은 본문으로 다시 보낸다
const cancelPending = { signature: null, key: null };
function cancelKeyFor(signature) {
  if (cancelPending.signature !== signature) { cancelPending.signature = signature; cancelPending.key = newKey(); }
  return cancelPending.key;
}

// ---- 이벤트(선착순 쿠폰) ----

const couponTemplatePath = (templateId) => `/api/v1/coupon-templates/${templateId}`;
const couponDialog = $('coupon-dialog');
let couponDialogCard;
const couponSeeds = {};
const CREATED_COUPONS_KEY = 'commerce-demo-created-coupons';
let createdCoupons = [];
try {
  const saved = JSON.parse(sessionStorage.getItem(CREATED_COUPONS_KEY));
  if (Array.isArray(saved)) createdCoupons = saved.filter((offer) => offer?.kind === 'first' && Number.isSafeInteger(offer.templateId) && offer.templateId > 0);
} catch { /* 저장소에 접근할 수 없어도 현재 탭에서 쿠폰을 확인할 수 있습니다 */ }

const COUPON_STATUS = { ISSUED: ['사용 가능', 'ok'], RESERVED: ['결제에 쓰는 중', 'warn'], USED: ['사용 완료', ''], EXPIRED: ['기간 만료', ''] };

async function pageMyCoupons(my) {
  if (!needLoginPage()) return;
  setView(null);
  const token = state.token;
  const result = await api('GET', '/api/v1/users/me/coupons');
  if (!alive(my) || token !== state.token) return;
  const heading = '<h1 class="page-title">내 쿠폰</h1>';
  if (result.status !== 200 || !Array.isArray(result.json)) {
    setView(`<div class="coupon-page">${heading}${empty('쿠폰 목록을 불러오지 못했습니다', errorText(result), '<button type="button" class="btn" data-do="reloadView">다시 시도</button>')}</div>`);
    return;
  }
  const tickets = result.json.map((coupon) => {
    const [label, kind] = COUPON_STATUS[coupon.status] ?? [coupon.status, ''];
    const discount = coupon.discountType === 'RATE' ? `${coupon.discountValue}% 할인` : `${won(coupon.discountValue)} 할인`;
    const terms = [];
    if (coupon.discountType === 'RATE' && coupon.maxDiscount) terms.push(`최대 ${won(coupon.maxDiscount)} 할인`);
    if (coupon.minOrderAmount > 0) terms.push(`${won(coupon.minOrderAmount)} 이상 구매 시`);
    return `<article class="coupon-card">
      <div class="coupon-card-main"><span class="coupon-card-mark">${icon('ticket')}</span><div class="coupon-card-details">
        <p class="coupon-card-amount">${esc(discount)}</p>
        <h2>${esc(coupon.name)}</h2>
        ${terms.length ? `<p class="coupon-card-meta">${esc(terms.join(' · '))}</p>` : ''}
        <p class="coupon-card-meta">${esc(String(coupon.expiresAt).slice(0, 10))}까지${coupon.source === 'COMPENSATION' ? ' · 보상 쿠폰' : ''}</p>
      </div></div>
      <div class="coupon-card-side"><span class="badge ${kind}">${esc(label)}</span></div>
    </article>`;
  });
  const contents = tickets.length
    ? `<div class="coupon-rows">${tickets.join('')}</div>`
    : empty('받은 쿠폰이 없습니다', '지금 받을 수 있는 쿠폰을 둘러보세요.', '<a class="btn" href="#/coupons">쿠폰 둘러보기</a>');
  setView(`<div class="coupon-page">${heading}${contents}</div>`);
}

function couponOffer(kind, templateId) {
  if (kind === 'first') {
    const created = createdCoupons.find((offer) => offer.templateId === templateId);
    if (created) return created;
  }
  const firstCome = kind === 'first';
  if (templateId === couponSeeds[kind]) {
    return { kind, templateId, name: firstCome ? '오픈 기념 선착순 쿠폰' : '첫 구매 할인 쿠폰', discountValue: firstCome ? 1000 : 3000 };
  }
  return { kind, templateId, name: firstCome ? '선착순 쿠폰' : '일반 할인 쿠폰' };
}

async function pageCoupons(my, [selectedKind, selectedId]) {
  setView(null);
  await demoSetup;
  if (!alive(my)) return;

  const offers = [];
  for (const kind of ['normal', 'first']) {
    const ids = new Set([couponSeeds[kind], Number($(`${kind}-id`).value)]);
    if (selectedKind === kind) ids.add(Number(selectedId));
    if (kind === 'first') createdCoupons.forEach((offer) => ids.add(offer.templateId));
    for (const id of ids) {
      if (Number.isSafeInteger(id) && id > 0) offers.push(couponOffer(kind, id));
    }
  }
  const cards = offers.map((offer) => {
    const firstCome = offer.kind === 'first';
    const id = `coupon-${offer.kind}-${offer.templateId}`;
    return `<article class="coupon-card coupon-offer" id="${id}" data-template-id="${offer.templateId}" data-kind="${offer.kind}">
      <div class="coupon-card-main"><span class="coupon-card-mark">${icon('ticket')}</span><div class="coupon-card-details">
        ${offer.discountValue ? `<p class="coupon-card-amount">${won(offer.discountValue)} 할인</p>` : ''}
        <h2 id="${id}-name" tabindex="-1">${esc(offer.name)}</h2>
        <p class="coupon-card-meta">${firstCome ? '선착순 · 수량 소진 시 마감' : '주문서에서 사용'}</p>
      </div></div>
      <div class="coupon-card-side">
        <button class="btn primary coupon-offer-button" type="button" data-do="claimCoupon" aria-haspopup="dialog" aria-describedby="${id}-name">쿠폰 받기</button>
        <a class="btn coupon-offer-button coupon-wallet-link" href="#/my-coupons" hidden>쿠폰함으로 가기</a>
        <p class="coupon-offer-status" role="status"></p>
      </div>
    </article>`;
  });
  setView(`<div class="coupon-page"><h1 class="page-title">쿠폰 모음</h1>${cards.length ? `<div class="coupon-rows">${cards.join('')}</div>` : empty('지금 받을 수 있는 쿠폰이 없습니다')}</div>`);

  const selectedCard = $(`coupon-${selectedKind}-${Number(selectedId)}`);
  if (selectedCard) selectedCard.querySelector('button').focus();
  if (!state.token || !cards.length) return;

  const token = state.token;
  const owned = await api('GET', '/api/v1/users/me/coupons');
  if (!alive(my) || token !== state.token || owned.status !== 200 || !Array.isArray(owned.json)) return;
  const ownedIds = new Set(owned.json.filter((coupon) => coupon.source !== 'COMPENSATION').map((coupon) => coupon.templateId));
  view.querySelectorAll('.coupon-offer').forEach((card) => {
    if (ownedIds.has(Number(card.dataset.templateId)) && !card.querySelector('button').disabled) couponReceived(card, true);
  });
}

function paintCoupon(card, label, message, disabled = false) {
  const button = card.querySelector('button');
  button.textContent = label;
  button.disabled = disabled;
  card.querySelector('.coupon-offer-status').textContent = message;
}

function paintCouponDialog(card, phase, title, description) {
  if (card !== couponDialogCard) return;
  const received = phase === 'issued' || phase === 'owned';
  couponDialog.dataset.phase = phase;
  show('coupon-dialog-title', title);
  show('coupon-dialog-description', description);
  $('coupon-dialog-wallet').hidden = !received;
  $('coupon-dialog-dismiss').hidden = received;
}

function openCouponDialog(card) {
  couponDialogCard = card;
  paintCouponDialog(card, 'pending', '쿠폰을 준비하고 있어요', card.querySelector('h2').textContent);
  couponDialog.showModal();
}

couponDialog.addEventListener('close', () => {
  if (couponDialog.open) return;
  const card = couponDialogCard;
  couponDialogCard = null;
  if (!card?.isConnected || document.activeElement !== document.body) return;
  const control = card.querySelector('.coupon-wallet-link:not([hidden]), button:enabled') ?? card.querySelector('h2');
  control.focus({ preventScroll: true });
});

function couponReceived(card, alreadyIssued = false) {
  const button = card.querySelector('button');
  const hadFocus = document.activeElement === button;
  const wallet = card.querySelector('.coupon-wallet-link');
  button.hidden = true;
  wallet.hidden = false;
  card.querySelector('.coupon-offer-status').textContent = '';
  if (hadFocus) wallet.focus({ preventScroll: true });
  if (!couponDialog.open) return;
  const title = alreadyIssued ? '이미 받은 쿠폰이에요' : '쿠폰을 받았어요!';
  const detail = card.querySelector('.coupon-card-amount')?.textContent ?? card.querySelector('h2').textContent;
  paintCouponDialog(card, alreadyIssued ? 'owned' : 'issued', title, detail);
}

function couponUnavailable(card, result) {
  const code = result.json?.code;
  if (code === 'SOLD_OUT') {
    paintCoupon(card, '소진됨', '준비된 쿠폰이 모두 소진됐습니다.', true);
    if (couponDialog.open) paintCouponDialog(card, 'unavailable', '쿠폰이 모두 소진됐어요', '다른 쿠폰도 둘러보세요.');
  } else if (['TEMPLATE_NOT_FOUND', 'NOT_FIRST_COME', 'USE_FIRST_COME_ENTRY'].includes(code)) {
    paintCoupon(card, '받을 수 없음', '현재 받을 수 없는 쿠폰입니다.', true);
    if (couponDialog.open) paintCouponDialog(card, 'unavailable', '쿠폰을 받을 수 없어요', '현재 받을 수 있는 쿠폰을 둘러보세요.');
  } else {
    const message = code === 'NOT_ADMITTED' ? '입장 시간이 지났습니다. 다시 시도해 주세요.' : errorText(result);
    paintCoupon(card, '다시 시도', message);
    if (couponDialog.open) paintCouponDialog(card, 'unavailable', '쿠폰을 받지 못했어요', message);
  }
}

async function pollCoupon(active, path, first, pending, wait) {
  let result = first;
  for (let round = 0; round < 120 && active() && result.status === 200 && result.json?.status === pending; round++) {
    await sleep(wait(result.json));
    if (!active()) return result;
    result = await api('GET', path, undefined, { tag: 'auto' });
  }
  return result;
}

async function claimFirstComeCoupon(card, base, active) {
  const entryPath = `${base}/entries/me`;
  let entry = await api('GET', entryPath);
  if (!active()) return;
  if (entry.status !== 200) {
    couponUnavailable(card, entry);
    return;
  }
  const alreadyIssued = entry.json?.status === 'ISSUED';
  if (entry.json?.status === 'NONE') {
    const joined = await api('POST', `${base}/queue`);
    if (!active()) return;
    if (joined.json?.code !== 'NO_WAITING_ROOM') {
      const queue = await pollCoupon(active, `${base}/queue/me`, joined, 'WAITING', (status) => status.pollAfterMs || 1000);
      if (!active()) return;
      if (queue.status === 200 && queue.json?.status === 'WAITING') {
        paintCoupon(card, '발급 상태 확인', '버튼을 눌러 발급 상태를 확인해 주세요.');
        if (couponDialog.open) paintCouponDialog(card, 'pending', '조금 더 시간이 걸리고 있어요', '창을 닫고 발급 상태를 다시 확인할 수 있어요.');
        return;
      }
      if (queue.status !== 200 || queue.json?.status !== 'ADMITTED') {
        couponUnavailable(card, queue.status === 200 ? { json: { code: 'NOT_ADMITTED' } } : queue);
        return;
      }
    }

    const accepted = await api('POST', `${base}/entries`);
    if (!active()) return;
    if (accepted.status !== 202 && accepted.json?.code !== 'ALREADY_ENTERED') {
      couponUnavailable(card, accepted);
      return;
    }
    entry = await api('GET', entryPath);
    if (!active()) return;
  }

  const result = await pollCoupon(active, entryPath, entry, 'PENDING', () => 500);
  if (!active()) return;
  if (result.status !== 200) {
    couponUnavailable(card, result);
    return;
  }
  switch (result.json?.status) {
    case 'ISSUED':
      couponReceived(card, alreadyIssued);
      break;
    case 'REJECTED':
      couponUnavailable(card, { json: { code: 'SOLD_OUT' } });
      break;
    default:
      paintCoupon(card, '발급 상태 확인', '버튼을 눌러 발급 상태를 다시 확인할 수 있습니다.');
      if (couponDialog.open) paintCouponDialog(card, 'pending', '조금 더 시간이 걸리고 있어요', '창을 닫고 발급 상태를 다시 확인할 수 있어요.');
  }
}

// ---- 알림 ----

async function pageNotifications(my) {
  if (!needLoginPage()) return;
  setView(null);
  const result = await refreshNotifications();
  if (!alive(my)) return;
  if (!Array.isArray(result?.json)) { setView(empty('알림을 불러오지 못했습니다', errorText(result ?? {}))); return; }
  state.notifSeen = state.notifTotal;
  renderBadges();
  const items = [...result.json].sort((a, b) => b.id - a.id);
  setView(`<h1 class="page-title">알림</h1>${items.length ? `<section class="panel">${items.map((item) => `<div class="notice-item">${icon('bell')}<div class="grow"><p>${esc(item.message)}</p><p class="sub">${esc(NOTICE_TYPE[item.type] ?? item.type)} · ${esc(NOTICE_STATUS[item.status] ?? item.status)}${item.orderId ? ` · <a href="#/orders/${item.orderId}">주문 ${item.orderId}</a>` : ''}</p></div></div>`).join('')}</section>` : empty('새 알림이 없습니다', '결제나 취소가 끝나면 여기에 알림이 옵니다.')}`);
}

// ---- 다른 사람들 활동(봇): 브라우저 안에서 실제 gateway API를 부른다 ----
// 구매 봇(고객 D·E·F)은 무작위 상품을 담고 구매하기 → 결제(가짜 PG 성공)까지 해서 order 사건 → catalog 랭킹을 실제로 바꾼다.
// 운영자 봇(admin)은 수십 초마다 전시 제목·문구를 바꾸고 공개하며 가끔 다른 지면을 열거나 내린다.

const bot = { run: 0, nextSlot: 0, pausedUntil: 0, users: [], admin: { who: '운영자 봇' }, all: [], products: [], productsAt: 0, hot: 0, hotUntil: 0, seeded: false, lastOperator: 0, entered: new Set(), counts: { bought: 0, failed: 0, operator: 0 } };

// 다른 사람들의 활동 한 줄: 패널의 「활동」 탭 피드에 쌓고, 쇼핑 화면에는 가리지 않는 작은 토스트로만 알린다
function feed(text) {
  const list = $('feed-list');
  const item = document.createElement('li');
  item.append(Object.assign(document.createElement('time'), { textContent: clock() }), Object.assign(document.createElement('span'), { textContent: text }));
  list.prepend(item);
  while (list.childElementCount > 40) list.lastElementChild.remove();
  toast(text, { kind: 'live' });
}

// 봇 요청 한 곳: 모든 봇 요청이 최소 간격(BOT_GAP)으로 줄을 서고, 429가 나면 한동안 쉰다
async function botApi(method, path, body, as = {}) {
  const start = Math.max(Date.now(), bot.nextSlot);
  bot.nextSlot = start + BOT_GAP;
  if (start > Date.now()) await sleep(start - Date.now());
  const result = await api(method, path, body, { ...as, tag: 'bot' });
  if (result.status === 429) bot.pausedUntil = Date.now() + 8000;
  return result;
}

async function botLogin(user, account) {
  if (user.token && Date.now() - user.at < 12 * 60 * 1000) return true; // 액세스 토큰은 15분 뒤 만료된다
  const as = { token: null, who: user.who };
  if (!user.signedUp && account !== ACCOUNTS.admin) {
    await retryTooMany(() => botApi('POST', '/api/v1/users', { ...account, name: user.who }, as));
    user.signedUp = true; // 이미 있으면 409라 그대로 로그인한다
  }
  const result = await retryTooMany(() => botApi('POST', '/api/v1/auth/tokens', account, as));
  user.token = result.json?.accessToken ?? null;
  user.at = Date.now();
  return Boolean(user.token);
}

async function botProducts(force = false) {
  if (!force && Date.now() - bot.productsAt < 20000 && bot.products.length) return;
  const result = await botApi('GET', '/api/v1/products?size=50', undefined, { token: null, who: '봇' });
  if (result.status !== 200) return;
  bot.productsAt = Date.now();
  bot.all = result.json?.items ?? [];
  bot.products = bot.all.filter((item) => !item.soldOut); // 품절 상품은 고르지 않는다
}

async function botCatalog() {
  bot.seeded = true;
  await botProducts(true);
  if (bot.products.length >= 5 || !(await botLogin(bot.admin, ACCOUNTS.admin))) return;
  const known = new Set(bot.all.map((item) => item.name));
  let made = 0;
  for (const [name, price, stock] of BOT_PRODUCTS) {
    if (known.has(name)) continue;
    const result = await botApi('POST', '/api/v1/products', { name, price, stock }, { token: bot.admin.token, who: bot.admin.who });
    if (result.status === 200) made++;
  }
  if (made) { feed(`새 상품 ${made}개가 등록됐어요`); await botProducts(true); }
}

async function botPurchase() {
  await botProducts();
  if (Date.now() > bot.hotUntil) { // 몇십 초마다 지금 잘 나가는 상품이 바뀌어 랭킹이 오르내린다
    bot.hotUntil = Date.now() + 25000 + Math.random() * 15000;
    bot.hot = pick(bot.products)?.productId;
  }
  const product = pick(bot.products.flatMap((item) => (item.productId === bot.hot ? [item, item, item] : [item])));
  const user = pick(bot.users);
  if (!product || !(await botLogin(user, user.account))) return;
  const as = { token: user.token, who: user.who };
  const skip = (result) => {
    if (['OUT_OF_STOCK', 'SKU_UNAVAILABLE'].includes(result.json?.code)) bot.products = bot.products.filter((item) => item.productId !== product.productId); // 재고가 바닥나면 다음 목록 갱신까지 건너뛴다
    bot.counts.failed++;
  };
  const abandon = async (result) => { // 담은 줄이 남아 다음 구매가 여러 개로 늘지 않게 뺀다
    await botApi('DELETE', `/api/v1/cart/items/${sku.skuId}`, undefined, as);
    skip(result);
  };
  const detail = await botApi('GET', `/api/v1/products/${product.productId}`, undefined, as);
  const sku = pick((detail.json?.skus ?? []).filter((item) => !item.soldOut));
  if (!sku) { bot.products = bot.products.filter((item) => item.productId !== product.productId); return; }
  const added = await botApi('POST', `/api/v1/cart/items/${sku.skuId}`, { quantity: 1 }, as);
  if (added.status !== 200) return skip(added);
  const sheet = await botApi('POST', '/api/v1/checkouts', { skuIds: [sku.skuId] }, as);
  if (sheet.status !== 201) return abandon(sheet);
  const placed = await botApi('POST', `/api/v1/checkouts/${sheet.json.checkoutId}/orders`, { expectedAmount: sheet.json.payAmount }, as);
  if (placed.status !== 200 || !placed.json?.attemptId) return abandon(placed);
  const authenticated = await botApi('POST', '/dev/toss/authenticate', { orderId: placed.json.attemptId, amount: placed.json.amount }, as);
  if (!authenticated.json?.paymentKey) { bot.counts.failed++; return; }
  const confirmed = await pgLock(() => botApi('POST', `/api/v1/orders/${placed.json.orderId}/payments/confirm`, { paymentKey: authenticated.json.paymentKey, paymentAttemptId: placed.json.attemptId, amount: placed.json.amount }, as));
  if (confirmed.status === 200) {
    bot.counts.bought++;
    feed(`${user.who}님이 '${product.name}' 상품을 구매했어요`);
  } else bot.counts.failed++;
}

async function botOperator() {
  if (!(await botLogin(bot.admin, ACCOUNTS.admin))) return;
  const as = { token: bot.admin.token, who: bot.admin.who };
  const list = await botApi('GET', '/api/v1/display/admin/exhibitions?size=50', undefined, as);
  const items = list.json?.items ?? [];
  const published = items.filter((item) => item.status === 'PUBLISHED');
  const drafts = items.filter((item) => item.status !== 'PUBLISHED');
  const roll = Math.random();
  if (!items.length) return;
  if (published.length > 1 && roll < 0.2) { // 가끔 지면을 내린다(공개된 것이 둘 이상일 때만, 하나는 늘 남긴다)
    const target = pick(published);
    const result = await botApi('POST', `/api/v1/display/admin/exhibitions/${target.exhibitionId}/withdraw`, undefined, as);
    if (result.status === 200) {
      if (Number($('exhibition-id').value) === target.exhibitionId) $('exhibition-id').value = published.find((item) => item !== target).exhibitionId; // 홈 배너는 남은 기획전으로 옮긴다
      feed(`기획전 '${target.title}'이 내려갔어요`);
      bot.counts.operator++;
    }
    return;
  }
  const opening = drafts.length > 0 && (roll < 0.5 || published.length === 0); // 가끔 다른 지면을 연다
  const target = opening ? pick(drafts) : pick(published);
  const current = await botApi('GET', `/api/v1/display/admin/exhibitions/${target.exhibitionId}`, undefined, as);
  if (current.status !== 200) return;
  const { startAt, endAt, sections, version } = current.json;
  const phrase = pick(ADMIN_TITLES);
  const title = `${current.json.title.replace(/ · .*$/, '')} · ${phrase}`;
  const edited = await botApi('PUT', `/api/v1/display/admin/exhibitions/${target.exhibitionId}`, { title, startAt, endAt, sections: sections.map((section, at) => (at === 0 ? { ...section, title: phrase } : section)), expectedVersion: version }, as);
  if (edited.status !== 200) return;
  if (opening) {
    const result = await botApi('POST', `/api/v1/display/admin/exhibitions/${target.exhibitionId}/publish`, { expectedVersion: edited.json.version }, as);
    if (result.status !== 200) return;
  }
  bot.counts.operator++;
  $('exhibition-id').value = target.exhibitionId; // 홈 배너가 방금 손본 기획전을 보여 준다
  feed(opening ? `기획전 '${title}'이 새로 열렸어요` : `기획전 '${title}' 문구가 바뀌었어요`);
}

async function botEvent() {
  const id = Number($('first-id').value);
  const user = bot.users.find((item) => !bot.entered.has(`${id}:${item.who}`));
  if (!(id > 0) || !user || !(await botLogin(user, user.account))) return;
  bot.entered.add(`${id}:${user.who}`);
  const row = await crowdEnter({ who: user.who, token: user.token }, `/api/v1/coupon-templates/${id}`, 'bot');
  if (row.outcome === 'ISSUED') feed(`${user.who}님이 선착순 쿠폰을 받았어요`);
}

function botStatus(text) {
  show('bot-out', text ?? `켜짐 · 구매 ${bot.counts.bought}건 · 실패 ${bot.counts.failed}건 · 전시 변경 ${bot.counts.operator}회`);
}

async function botLoop(run) {
  while (bot.run === run) {
    const now = Date.now();
    try {
      if (!bot.seeded) await botCatalog();
      else if (now - bot.lastOperator > 30000 + Math.random() * 15000) { // 전시는 수십 초마다
        bot.lastOperator = now;
        await botOperator();
      } else if ($('bot-event').checked && Number($('first-id').value) > 0 && bot.users.some((item) => !bot.entered.has(`${Number($('first-id').value)}:${item.who}`)) && Math.random() < 0.3) {
        await botEvent();
      } else await botPurchase();
    } catch (error) {
      bot.counts.failed++;
      reportError('봇', error);
    }
    if (bot.run === run) botStatus(Date.now() < bot.pausedUntil ? '켜짐 · 429가 나서 잠시 쉬는 중' : undefined);
    await sleep(Math.max(300, 3000 + Math.random() * 2000 - (Date.now() - now))); // 한 바퀴(구매 한 건)가 3~5초마다 돈다
    while (bot.run === run && Date.now() < bot.pausedUntil) await sleep(500);
  }
}

function setActivity(on) {
  bot.run++;
  document.documentElement.classList.toggle('bots-on', on); // 패널이 접혀 있어도 탭에 켜짐 점이 보인다
  if (!on) { botStatus('꺼짐'); return; }
  bot.users = bot.users.length ? bot.users : BOT_NAMES.map((name) => ({ who: `고객 ${name}`, account: { email: `demo-bot-${name.toLowerCase()}@commerce.local`, password: PASSWORD } }));
  bot.lastOperator = Date.now() - 20000; // 켜고 10초쯤 뒤에 첫 전시 변경이 보이게 한다
  $('auto-refresh').checked = true;
  syncRefresh();
  feed('다른 사람들 활동을 켰어요');
  botStatus();
  botLoop(bot.run).catch((error) => reportError('봇', error));
}

let refreshTimer = null;
function syncRefresh() {
  clearInterval(refreshTimer);
  refreshTimer = $('auto-refresh').checked ? setInterval(() => refreshHome().catch((error) => reportError('자동 새로고침', error)), 4000) : null;
}

// ---- 선착순 쿠폰: 여러 명이 동시에(개발 도구) ----

async function crowdMember(number, stamp) {
  const who = `손님${number}`;
  const account = { email: `demo-crowd-${stamp}-${number}@commerce.local`, password: PASSWORD };
  await retryTooMany(() => api('POST', '/api/v1/users', { ...account, name: who }, { token: null, who }));
  const logged = await retryTooMany(() => api('POST', '/api/v1/auth/tokens', account, { token: null, who }));
  return { who, token: logged.status === 200 ? logged.json?.accessToken ?? null : null };
}

async function crowdEnter(member, base, tag) {
  if (!member.token) return { who: member.who, queue: '건너뜀', entry: '건너뜀', outcome: '로그인 실패' };
  const call = (method, path) => retryTooMany(() => api(method, path, undefined, { token: member.token, who: member.who, tag }));
  let queue = await call('POST', `${base}/queue`);
  for (let round = 0; round < 60 && queue.status === 200 && queue.json?.status === 'WAITING'; round++) {
    await sleep(queue.json.pollAfterMs || 1000);
    queue = await call('GET', `${base}/queue/me`);
  }
  const admitted = queue.status === 200 && queue.json?.status === 'ADMITTED';
  const noWaitingRoom = queue.status === 404 && queue.json?.code === 'NO_WAITING_ROOM';
  if (!admitted && !noWaitingRoom) {
    const outcome = queue.status === 200 ? '입장하지 못함' : errorText(queue);
    return { who: member.who, queue: brief(queue), entry: '건너뜀', outcome };
  }
  const entered = await call('POST', `${base}/entries`);
  let outcome = entered.json?.code ?? entered.status;
  if (entered.status === 202 || entered.json?.code === 'ALREADY_ENTERED') {
    for (let round = 0; round < 30; round++) {
      const result = await call('GET', `${base}/entries/me`);
      outcome = result.status === 200 ? result.json?.status : errorText(result);
      if (outcome !== 'PENDING') break;
      if (round < 29) await sleep(700);
    }
  }
  return { who: member.who, queue: brief(queue), entry: entered.status, outcome };
}

// ---- 동작 표: 버튼의 data-do 값과 이름이 같다 ----

const actions = {
  adminReload: () => route(),
  reloadView: () => route(),
  login: (button) => login(button.dataset.account),
  logout() {
    resetShopper();
    renderUser();
    closeMenu();
    route();
  },
  toggleMenu() {
    const menu = $('user-menu');
    menu.hidden = !menu.hidden;
    $('user-btn').setAttribute('aria-expanded', String(!menu.hidden));
  },
  devToggle: () => devSet(!dev.open),
  devClose: () => devSet(false),
  devTab(button) {
    dev.tab = button.dataset.tab;
    devApply();
    devSave();
  },
  health,
  logClear() { $('log').replaceChildren(); $('log-count').textContent = 0; },
  logFilter() {
    $('log').classList.toggle('hide-bot', $('log-hide-bot').checked);
    $('log').classList.toggle('hide-auto', $('log-hide-auto').checked);
  },
  botToggle: (input) => setActivity(input.checked),
  refreshToggle: syncRefresh,

  // 상품·장바구니
  pdpQty(button) {
    const input = $('pdp-qty');
    input.value = Math.min(99, Math.max(1, (Number(input.value) || 1) + Number(button.dataset.delta)));
    updatePdp();
  },
  async cartAdd(button) {
    if (needLogin()) return;
    if (button.disabled) return;
    const sku = document.querySelector('input[name=sku]:checked');
    if (!sku) { toast('옵션을 골라 주세요', { kind: 'bad' }); return; }
    const token = state.token;
    const my = state.gen;
    button.disabled = true;
    button.setAttribute('aria-busy', 'true');
    try {
      const result = await api('POST', `/api/v1/cart/items/${sku.value}`, { quantity: Math.max(1, Number($('pdp-qty').value) || 1) });
      if (token !== state.token) return;
      if (result.status !== 200) { toast(errorText(result), { kind: 'bad' }); return; }
      toast('장바구니에 담았습니다', { href: '#/cart', label: '장바구니 보기' });
      if (alive(my)) view.dispatchEvent(new Event('cart:item-added'));
      await refreshCart();
    } finally {
      if (alive(my) && button.isConnected) {
        button.removeAttribute('aria-busy');
        updatePdp();
      }
    }
  },
  async cartQty(button) {
    const row = button.closest('.line');
    if (row.getAttribute('aria-busy') === 'true') return;
    const my = state.gen;
    const { sku, delta, qty } = button.dataset;
    const quantity = Number(qty) + Number(delta);
    if (quantity < 1) return;
    const restoreFocus = document.activeElement === button;
    row.setAttribute('aria-busy', 'true');
    const result = await api('PUT', `/api/v1/cart/items/${sku}`, { quantity });
    if (!alive(my)) return;
    if (result.status !== 200) toast(errorText(result), { kind: 'bad' });
    await pageCart(my);
    if (restoreFocus && alive(my) && document.activeElement === document.body) {
      const buttons = view.querySelectorAll(`[data-do=cartQty][data-sku="${sku}"]:enabled`);
      ([...buttons].find((control) => control.dataset.delta === delta) ?? buttons[0])?.focus({ preventScroll: true });
    }
  },
  async cartRemove(button) {
    const my = state.gen;
    const result = await api('DELETE', `/api/v1/cart/items/${button.dataset.sku}`);
    if (result.status !== 200) toast(errorText(result), { kind: 'bad' });
    if (alive(my)) await pageCart(my);
  },

  // 구매하기 → 주문서 → 결제하기
  async checkoutCreate(button) {
    if (button.disabled) return;
    const skuIds = [...document.querySelectorAll('.cart-pick:checked')].map((box) => Number(box.value));
    if (!skuIds.length) { toast('구매할 상품을 골라 주세요', { kind: 'bad' }); return; }
    button.disabled = true;
    button.setAttribute('aria-busy', 'true');
    const my = state.gen;
    const result = await api('POST', '/api/v1/checkouts', { skuIds });
    if (!alive(my)) return;
    if (!result.json?.checkoutId) {
      button.removeAttribute('aria-busy');
      updateCartSummary();
      toast(errorText(result), { kind: 'bad' });
      return;
    }
    state.checkout = result.json;
    state.payment = null;
    location.hash = `#/checkout/${result.json.checkoutId}`;
  },
  async checkoutCoupon(radio) {
    const my = state.gen;
    const restoreFocus = document.activeElement === radio;
    view.querySelectorAll('input[name=coupon], [data-do=checkoutPay], [data-do=couponIssue]').forEach((control) => { control.disabled = true; });
    const result = await api('PUT', `/api/v1/checkouts/${state.checkout.checkoutId}/coupon`, { userCouponId: radio.value ? Number(radio.value) : null });
    if (!alive(my)) return;
    if (result.json?.checkoutId) state.checkout = result.json;
    else toast(errorText(result), { kind: 'bad' });
    renderCheckout();
    if (restoreFocus && document.activeElement === document.body) document.querySelector('input[name=coupon]:checked')?.focus({ preventScroll: true });
  },
  async couponIssue(button) {
    if (button.disabled) return;
    button.disabled = true;
    const my = state.gen;
    const id = state.checkout.checkoutId;
    try {
      if (!$('normal-id').value) await demoSetup;
      if (!$('normal-id').value) await loadDemoSetup();
      if (!alive(my)) return;
      const templateId = Number($('normal-id').value);
      if (!Number.isSafeInteger(templateId) || templateId <= 0) { toast('지금 받을 수 있는 쿠폰이 없습니다.'); return; }
      const result = await api('POST', `/api/v1/coupon-templates/${templateId}/issue`);
      if (!alive(my)) return;
      if (result.status !== 200) { toast(errorText(result), { kind: 'bad' }); return; }
      toast('쿠폰을 받았습니다');
      await pageCheckout(my, [id]);
    } finally {
      if (button.isConnected) button.disabled = state.checkout?.status !== 'OPEN' || Date.parse(state.checkout.expiresAt) <= Date.now();
    }
  },
  async checkoutPay(button) {
    if (button.disabled) return;
    view.querySelectorAll('input[name=coupon], [data-do=checkoutPay], [data-do=couponIssue]').forEach((control) => { control.disabled = true; });
    button.setAttribute('aria-busy', 'true');
    const my = state.gen;
    const sheet = state.checkout;
    if (sheet.status !== 'OPEN' || Date.parse(sheet.expiresAt) <= Date.now()) { renderCheckout(); return; }
    const result = await api('POST', `/api/v1/checkouts/${sheet.checkoutId}/orders`, { expectedAmount: sheet.payAmount });
    if (!alive(my)) return;
    if (result.status === 200 && result.json?.attemptId) {
      goPayment({ checkoutId: sheet.checkoutId, orderId: result.json.orderId, attemptId: result.json.attemptId, amount: result.json.amount });
      return;
    }
    toast(errorText(result), { kind: 'bad' });
    const fresh = await api('GET', `/api/v1/checkouts/${sheet.checkoutId}`); // 주문서가 달라졌을 수 있으니 다시 보여 준다
    if (!alive(my)) return;
    if (fresh.json?.checkoutId) state.checkout = fresh.json;
    renderCheckout();
  },
  pgPay,
  retryPay: () => prepareOrderPayment(state.payment.orderId, state.checkout?.selectedUserCouponId ?? null, state.payment),
  async resumePay() { // 주문 상세의 결제 대기 주문: 준비된 시도가 있으면 그대로 결제창으로, 없으면 쿠폰 없이 다시 준비
    const order = state.order;
    const ready = readyAttempt(order);
    state.checkout = { items: order.items.map((item) => ({ name: item.productName })) }; // 결제창의 상품 이름용
    if (ready) { goPayment({ orderId: order.orderId, attemptId: ready.attemptId, amount: ready.amount }); return; }
    await prepareOrderPayment(order.orderId, null);
  },

  // 취소
  cancelAsk(button) {
    const order = state.order;
    const all = button.dataset.mode === 'all';
    const quantities = {};
    document.querySelectorAll('.cancel-qty').forEach((input) => { if (Number(input.value) > 0) quantities[input.dataset.item] = Number(input.value); });
    if (!all && !Object.keys(quantities).length) { toast('취소할 수량을 입력해 주세요', { kind: 'bad' }); return; }
    state.cancelPlan = { orderId: order.orderId, body: { quantities: all ? null : quantities } };
    const bar = $('cancel-confirm');
    bar.hidden = false;
    bar.innerHTML = `<span>${all ? '남은 상품을 모두' : `선택한 ${Object.values(quantities).reduce((sum, count) => sum + count, 0)}개를`} 취소할까요?</span><span><button class="btn primary" data-do="cancelGo">취소 진행</button> <button class="btn" data-do="cancelBack">돌아가기</button></span>`;
  },
  cancelBack() { $('cancel-confirm').hidden = true; },
  async cancelGo() {
    const my = state.gen;
    const { orderId, body } = state.cancelPlan;
    const key = cancelKeyFor(JSON.stringify([orderId, body]));
    const known = state.notifTotal;
    const result = await api('POST', `/api/v1/orders/${orderId}/cancel`, body, { headers: { 'Idempotency-Key': key } });
    if (result.status > 0 && result.status < 500) cancelPending.signature = null; // 답을 받았으면 다음 취소는 새 키
    if (result.status !== 200) { toast(`${errorText(result)}${result.status === 0 || result.status >= 500 ? ' · 같은 버튼을 다시 누르면 같은 키로 다시 보냅니다' : ''}`, { kind: 'bad' }); return; }
    toast(`취소했습니다 · ${won(result.json?.refund)} 환불`);
    pollNotifications(known, '취소 알림이 도착').catch((error) => reportError('알림 확인', error));
    if (alive(my)) await pageOrder(my, orderId);
  },

  // 쿠폰 받기
  async claimCoupon(button) {
    if (button.disabled || button.hidden || couponDialog.open) return;
    if (needLogin()) return;
    const card = button.closest('.coupon-offer');
    const my = state.gen;
    const token = state.token;
    const active = () => alive(my) && card.isConnected && token === state.token;
    const base = couponTemplatePath(card.dataset.templateId);
    openCouponDialog(card);
    paintCoupon(card, '발급 중', '', true);

    if (card.dataset.kind === 'first') {
      await claimFirstComeCoupon(card, base, active);
      return;
    }
    const result = await api('POST', `${base}/issue`);
    if (!active()) return;
    if (result.status === 200 || result.json?.code === 'ALREADY_ISSUED') {
      couponReceived(card, result.status !== 200);
    } else {
      couponUnavailable(card, result);
    }
  },
  async restartFirstCome(button) {
    if (button.disabled) return;
    const quantity = $('first-quantity');
    if (!quantity.validity.valid) {
      show('first-out', '발급 수량을 1장 이상의 정수로 입력해 주세요.');
      quantity.focus();
      return;
    }
    const maxIssueCount = quantity.valueAsNumber;
    const my = state.gen;
    const link = $('first-open');
    button.disabled = true;
    quantity.disabled = true;
    show('first-out', '쿠폰을 만들고 있어요.');
    try {
      const name = `데모 선착순 ${clock()}`;
      const result = await opsApi('POST', '/api/v1/coupon-templates', {
        name,
        discountType: 'FIXED', discountValue: 1000, minOrderAmount: 0, maxIssueCount, validDays: 30, firstCome: true, waitingRoom: true,
      });
      const templateId = result.json?.templateId;
      if (result.status !== 200 || !Number.isSafeInteger(templateId) || templateId <= 0) {
        show('first-out', `쿠폰을 만들지 못했어요. ${result.status === 200 ? '쿠폰 번호를 확인할 수 없어요.' : errorText(result)}`);
        return;
      }
      $('first-id').value = templateId;
      createdCoupons = [...createdCoupons, { kind: 'first', templateId, name, discountValue: 1000, maxIssueCount }];
      try { sessionStorage.setItem(CREATED_COUPONS_KEY, JSON.stringify(createdCoupons)); } catch { /* 저장이 막혀도 현재 탭에서 계속 볼 수 있습니다 */ }
      show('first-out', `선착순 쿠폰 ${maxIssueCount.toLocaleString('ko-KR')}장을 준비했습니다. 쿠폰 번호 ${templateId}`);
      const target = `#/coupons/first/${templateId}`;
      link.href = target;
      link.hidden = false;
      if (alive(my)) {
        if (!dev.wide.matches) devSet(false);
        location.hash = target;
      }
    } finally {
      button.disabled = false;
      quantity.disabled = false;
    }
  },
  openCreatedCoupon() {
    if (!dev.wide.matches) devSet(false);
  },
  async crowd(button) {
    const base = couponTemplatePath(idOf('first-id'));
    const count = Math.min(idOf('crowd-count'), 20);
    const stamp = Date.now();
    button.disabled = true;
    try {
      show('crowd-out', `사용자 ${count}명을 만드는 중…`);
      const members = [];
      for (let number = 1; number <= count; number++) members.push(await crowdMember(number, stamp));
      show('crowd-out', '동시에 응모하는 중…');
      const rows = await Promise.all(members.map((member) => crowdEnter(member, base)));
      const issued = rows.filter((row) => row.outcome === 'ISSUED').length;
      show('crowd-out', `${count}명 중 발급 ${issued}명, 나머지 ${count - issued}명\n${rows.map((row) => `${row.who}: 대기열 ${row.queue} → 응모 ${row.entry} → ${row.outcome}`).join('\n')}`);
    } finally {
      button.disabled = false;
    }
  },

  // 전시(admin이 바꾸고 손님이 반복해서 봅니다)
  async exList() {
    const result = await opsApi('GET', '/api/v1/display/admin/exhibitions?size=50');
    fillSelect('ex-select', result.json?.items ?? [], (item) => `${item.exhibitionId} · ${item.status} · ${item.title}`, (item) => item.exhibitionId);
    if ($('ex-select').value) $('exhibition-id').value = $('ex-select').value;
  },
  async exEdit() {
    const id = idOf('exhibition-id');
    const current = await opsApi('GET', `/api/v1/display/admin/exhibitions/${id}`);
    if (current.status !== 200) return;
    const { startAt, endAt, sections, version } = current.json;
    const title = `${current.json.title.replace(/ · \d\d:\d\d:\d\d$/, '')} · ${clock()}`;
    const result = await opsApi('PUT', `/api/v1/display/admin/exhibitions/${id}`, { title, startAt, endAt, sections, expectedVersion: version });
    if (result.status === 200) startWatch('exhibition', `제목 수정(${title})`, (viewResult) => viewResult.json?.title === title);
  },
  async exPublish() {
    const id = idOf('exhibition-id');
    const current = await opsApi('GET', `/api/v1/display/admin/exhibitions/${id}`);
    if (current.status !== 200) return;
    const result = await opsApi('POST', `/api/v1/display/admin/exhibitions/${id}/publish`, { expectedVersion: current.json.version });
    if (result.status === 200) startWatch('exhibition', '공개', (viewResult) => viewResult.status === 200);
  },
  async exWithdraw() {
    const result = await opsApi('POST', `/api/v1/display/admin/exhibitions/${idOf('exhibition-id')}/withdraw`);
    if (result.status === 200) startWatch('exhibition', '내리기(404)', (viewResult) => viewResult.status === 404);
  },
  async exView() {
    const result = await fetchExhibition(idOf('exhibition-id'));
    const json = result.json || {};
    show('view-out', `${brief(result)}${json.title ? ` · ${json.title} · v${json.version} · asOf ${json.asOf}${json.stale ? ' · stale' : ''}` : ''}`);
  },
  exLoop: (button) => toggleLoop('exLoop', button, actions.exView, 1000),

  // 검색(개발 도구)
  async searchDev() {
    const result = await fetchSearch($('keyword').value, 10);
    const json = result.json || {};
    show('search-out', `${brief(result)} · ${json.items?.length ?? 0}건 · ${json.source ?? ''}`);
  },
  searchLoop: (button) => toggleLoop('searchLoop', button, actions.searchDev, 1000),
  async popular() {
    const result = await api('GET', '/api/v1/catalog/popular?limit=10', undefined, guest);
    show('search-out', `${brief(result)} · ${(result.json?.items ?? []).map((item) => `${item.rank}.${item.name}`).join(' ')}`);
  },
  async searchProduct(button) {
    button.disabled = true;
    try {
      const names = new Set();
      let before;
      do {
        const page = await opsApi('GET', `/api/v1/admin/products?size=50${before ? `&before=${before}` : ''}`);
        if (page.status !== 200) { show('search-out', errorText(page)); return; }
        page.json.items.forEach((product) => names.add(product.name));
        before = page.json.nextBefore;
      } while (before);
      const sample = SEARCH_PRODUCTS.find((product) => !names.has(product.name));
      if (!sample) { show('search-out', '준비된 상품을 모두 등록했습니다.'); return; }
      const result = await opsApi('POST', '/api/v1/products', sample);
      if (result.status !== 200) { show('search-out', errorText(result)); return; }
      $('keyword').value = sample.name;
      startWatch('search', `새 상품 색인(${sample.name})`, (searchResult) => (searchResult.json?.items ?? []).some((item) => item.productId === result.json.productId));
    } finally {
      button.disabled = false;
    }
  },
  notificationLoop: (button) => toggleLoop('notificationLoop', button, refreshNotifications, 2000),

  // 재고 탭
  async stockPick(select) {
    stock.productId = Number(select.value) || null;
    stock.last = null;
    $('stock-rows').replaceChildren();
    $('stock-log').replaceChildren();
    await readStock('상품 고름');
  },
  stockRefresh: () => readStock('다시 읽기'),
  async stockSet(button) {
    const input = $(`stock-in-${button.dataset.sku}`);
    if (!input.reportValidity()) return;
    const value = input.valueAsNumber;
    const result = await opsApi('PATCH', `/api/v1/products/${stock.productId}/skus/${button.dataset.sku}`, { stock: value });
    if (result.status !== 200) { toast(errorText(result), { kind: 'bad' }); return; }
    if (input.isConnected) await readStock(`운영자가 재고를 ${value}로 조정`);
  },
};

// ---- 운영자(개발 도구): 쇼핑 중인 계정은 그대로 두고 운영자 계정으로 따로 로그인해 부른다 ----

const OPS = { who: '운영자', token: null, at: 0 };
async function opsApi(method, path, body, extra = {}) {
  if (!OPS.token || Date.now() - OPS.at > 12 * 60 * 1000) { // 액세스 토큰은 15분 뒤 만료된다
    const login = await api('POST', '/api/v1/auth/tokens', ACCOUNTS.admin, { token: null, who: OPS.who });
    if (login.status !== 200) { toast(`운영자 로그인 실패(${errorText(login)})`, { kind: 'bad' }); return login; }
    OPS.token = login.json.accessToken;
    OPS.at = Date.now();
    if ($('ops-who')) $('ops-who').textContent = `운영자: ${ACCOUNTS.admin.email}로 로그인됨(쇼핑 계정과 별개)`;
  }
  return api(method, path, body, { token: OPS.token, who: OPS.who, ...extra });
}

// ---- 재고 탭: 고른 상품의 SKU 재고를 보여 주고, 내 쓰기 요청 뒤마다 다시 읽어 바뀐 순간을 기록한다 ----

const SKU_STATUS = { ON_SALE: '판매 중', SUSPENDED: '판매 중지', DELETED: '삭제됨' };
const WRITE_LABEL = [[/\/checkouts\/\d+\/orders$/, '결제하기(주문 생성)'], [/\/checkouts$/, '주문서 만들기'], [/\/checkouts\/\d+\/coupon$/, '쿠폰 고르기'], [/\/cart\/items/, '장바구니 변경'], [/\/payments\/prepare$/, '결제 준비'], [/\/payments\/confirm$/, '결제 승인'], [/\/abandon$/, '결제 포기'], [/\/cancel$/, '주문 취소']];
const stock = { productId: null, last: null, sequence: 0, poll: null };
const writeLabel = (method, path) => (WRITE_LABEL.find(([pattern]) => pattern.test(path))?.[1] ?? `${method} ${path.replace(/^\/api\/v1/, '')}`);

function stockAfterWrite(method, path) {
  if (!stock.productId && state.productId) stock.productId = state.productId;
  if (!stock.productId) return;
  readStock(writeLabel(method, path)).catch((error) => reportError('재고 읽기', error));
}

async function fillStockProducts() {
  const result = await api('GET', '/api/v1/products?size=50', undefined, { ...guest, tag: 'auto' });
  const items = result.json?.items ?? [];
  if (!stock.productId) stock.productId = state.productId ?? items[0]?.productId ?? null;
  if (stock.productId && !items.some((item) => item.productId === stock.productId)) {
    items.unshift({ productId: stock.productId, name: '선택한 상품' });
  }
  fillSelect('stock-product', items, (item) => `${item.productId} · ${item.name}`, (item) => item.productId);
  if (stock.productId) $('stock-product').value = String(stock.productId);
}

async function readStock(reason) {
  const productId = stock.productId;
  const sequence = ++stock.sequence;
  if (!productId) { $('stock-read').textContent = '상품을 고르세요.'; return; }
  const result = await opsApi('GET', `/api/v1/products/${productId}/skus`, undefined, { tag: 'auto' });
  if (productId !== stock.productId || sequence !== stock.sequence) return;
  if (result.status !== 200) { $('stock-read').textContent = `재고 조회 실패 · ${errorText(result)}`; return; }
  const option = $('stock-product').selectedOptions[0];
  if (option && Number(option.value) === productId) option.textContent = `${productId} · ${result.json.name}`;
  const skus = result.json.skus ?? [];
  const now = Object.fromEntries(skus.map((sku) => [sku.skuId, sku.stock]));
  if (stock.last && stock.last.productId === stock.productId) {
    skus.forEach((sku) => {
      const before = stock.last.stocks[sku.skuId];
      if (before != null && before !== sku.stock) {
        const delta = sku.stock - before;
        const item = document.createElement('li');
        item.innerHTML = `<span class="t">${clock()}</span> <b>${esc(result.json.name)} · ${esc(skuLabel(sku))}</b> ${before} → ${sku.stock} <span class="${delta < 0 ? 'down' : 'up'}">(${delta > 0 ? '+' : ''}${delta})</span><br><span class="hint">직전: ${esc(reason)}</span>`;
        $('stock-log').prepend(item);
      }
    });
  }
  stock.last = { productId: stock.productId, stocks: now };
  const rows = $('stock-rows');
  for (const row of Array.from(rows.rows)) {
    if (!(row.dataset.sku in now)) row.remove();
  }
  for (const sku of skus) {
    let input = $(`stock-in-${sku.skuId}`);
    if (!input) {
      const row = rows.insertRow();
      row.dataset.sku = sku.skuId;
      row.innerHTML = `<td></td><td class="num"><b></b></td><td></td><td><input type="number" min="0" max="10000000" step="1" required id="stock-in-${sku.skuId}"> <button type="button" class="btn sm" data-do="stockSet" data-sku="${sku.skuId}">저장</button></td>`;
      input = row.querySelector('input');
    }
    const row = input.closest('tr');
    row.cells[0].textContent = skuLabel(sku);
    row.cells[1].firstElementChild.textContent = sku.stock;
    row.cells[2].textContent = SKU_STATUS[sku.status] ?? sku.status;
    input.setAttribute('aria-label', `${skuLabel(sku)} 재고`);
    if (input.value === input.defaultValue) input.value = sku.stock;
    input.defaultValue = sku.stock;
    input.disabled = row.querySelector('button').disabled = sku.status === 'DELETED';
  }
  $('stock-read').textContent = `${clock()}에 읽음 · ${reason}`;
}

function stockEnter() {
  fillStockProducts().then(() => readStock('탭 열기')).catch((error) => reportError('재고 탭', error));
}

function stockPolling() { // 재고 탭이 보이는 동안만 5초마다 다시 읽는다(만료 배치가 돌려주는 순간을 잡으려고)
  clearInterval(stock.poll);
  if (dev.open && dev.tab === 'stock') stock.poll = setInterval(() => readStock('시간 경과(만료 배치 등)').catch(() => {}), 5000);
}

// ---- 연결 ----

document.addEventListener('click', async (event) => {
  if (!event.target.closest('.menu')) closeMenu();
  const button = event.target.closest('[data-do]');
  if (!button) return;
  try {
    await actions[button.dataset.do](button);
  } catch (error) {
    reportError(button.dataset.do, error);
  }
});

view.addEventListener('change', (event) => {
  const target = event.target;
  if (target.matches('input[name=sku]')) updatePdp();
  else if (target.matches('#pdp-qty')) { target.value = Math.min(99, Math.max(1, Number(target.value) || 1)); updatePdp(); }
  else if (target.matches('.cart-pick')) {
    if (target.checked) state.unpicked.delete(Number(target.value)); else state.unpicked.add(Number(target.value));
    updateCartSummary();
  } else if (target.matches('input[name=coupon]')) actions.checkoutCoupon(target).catch((error) => reportError('쿠폰 고르기', error));
  else if (target.matches('.cancel-qty')) target.value = Math.min(Number(target.max), Math.max(0, Number(target.value) || 0));
});
document.addEventListener('change', (event) => {
  if (event.target.id === 'ex-select') $('exhibition-id').value = event.target.value;
  if (event.target.id === 'stock-product') actions.stockPick(event.target).catch((error) => reportError('재고 상품 고르기', error));
});

$('search-form').addEventListener('submit', (event) => {
  event.preventDefault();
  const keyword = $('search-q').value.trim();
  const target = keyword ? `#/search/${encodeURIComponent(keyword)}` : '#/products';
  if (location.hash === target) route(); else location.hash = target;
});
window.addEventListener('hashchange', route);
document.addEventListener('keydown', (event) => {
  if (event.key === 'Escape' && !$('user-menu').hidden && !(dev.open && !dev.wide.matches)) {
    event.preventDefault();
    closeMenu();
    $('user-btn').focus({ preventScroll: true });
  }
});

// ---- 개발 도구 패널: 오른쪽 가장자리에 붙는다. 펼침·폭·탭은 localStorage에 기억한다(막힌 환경에서는 기억만 못 한다) ----

const DEV_KEY = 'commerce-demo-dev';
const DEV_TABS = ['log', 'stock', 'pg', 'admin', 'activity', 'seed'];
// open: 지금 펼침, keep: 넓은 화면에서 기억해 둔 펼침(서랍 모드에서 열고 닫는 것은 기억을 바꾸지 않는다)
const dev = { open: false, keep: false, width: 360, tab: 'log', wide: matchMedia('(min-width: 900px)') };
const devWidth = (px) => Math.round(Math.max(300, Math.min(640, px))); // 저장하는 폭. 창이 좁아 쇼핑 화면이 480px 아래로 줄 때의 한도는 CSS가 따로 건다

function devLoad() {
  try {
    return JSON.parse(localStorage.getItem(DEV_KEY)) ?? {};
  } catch (blocked) {
    return {}; // 읽기가 막혔거나 값이 깨졌으면 기본값으로 시작한다
  }
}

function devSave() {
  try {
    localStorage.setItem(DEV_KEY, JSON.stringify({ open: dev.keep, width: dev.width, tab: dev.tab }));
  } catch (blocked) {
    dev.unsaved = true; // 쓰기가 막혀도 화면은 그대로 동작한다
  }
}

function devApply() {
  const root = document.documentElement;
  root.classList.toggle('dev-open', dev.open);
  root.style.setProperty('--dev-w', `max(300px, min(${dev.width}px, 100vw - 520px))`);
  const modal = dev.open && !dev.wide.matches;
  const panel = $('dev-panel');
  document.querySelector('.site').inert = modal;
  panel.inert = !dev.open;
  if (modal) {
    panel.setAttribute('role', 'dialog');
    panel.setAttribute('aria-modal', 'true');
    panel.setAttribute('aria-label', '개발 도구');
  } else {
    panel.removeAttribute('role');
    panel.removeAttribute('aria-modal');
    panel.removeAttribute('aria-label');
  }
  $('dev-toggle').setAttribute('aria-expanded', String(dev.open));
  $('dev-resize').setAttribute('aria-valuenow', String(dev.width));
  DEV_TABS.forEach((name) => {
    const on = name === dev.tab;
    $(`tab-${name}`).setAttribute('aria-selected', String(on));
    $(`tab-${name}`).tabIndex = on ? 0 : -1;
    $(`pane-${name}`).hidden = !on;
  });
  if (dev.tab === 'log') $('log').scrollTop = $('log').scrollHeight;
  const showing = dev.open && dev.tab === 'stock';
  if (showing && !stock.showing) stockEnter();
  stock.showing = showing;
  stockPolling();
}

function devSet(open) {
  const restoreFocus = !open && $('dev-panel').contains(document.activeElement);
  dev.open = open;
  if (dev.wide.matches) dev.keep = open;
  devApply();
  if (restoreFocus) $('dev-toggle').focus({ preventScroll: true });
  devSave();
  if (open) requestAnimationFrame(() => $(`tab-${dev.tab}`).focus({ preventScroll: true }));
}

function devInit() {
  const saved = devLoad();
  dev.keep = saved.open === true;
  dev.width = devWidth(Number(saved.width) || dev.width);
  dev.tab = DEV_TABS.includes(saved.tab) ? saved.tab : dev.tab;
  dev.open = dev.wide.matches && dev.keep;
  devApply();
  requestAnimationFrame(() => requestAnimationFrame(() => document.documentElement.classList.remove('dev-boot'))); // 기억한 상태로 처음 그릴 때는 열리는 움직임을 쓰지 않는다
  dev.wide.addEventListener('change', () => { dev.open = dev.wide.matches && dev.keep; devApply(); }); // 좁아지면 서랍은 닫힌 채로 시작한다

  const handle = $('dev-resize');
  const resize = (px) => { dev.width = devWidth(Math.min(px, innerWidth - 520)); devApply(); };
  handle.addEventListener('pointerdown', (event) => {
    if (!event.isPrimary || event.button !== 0) return;
    handle.setPointerCapture(event.pointerId);
    document.documentElement.classList.add('dev-drag');
  });
  handle.addEventListener('pointermove', (event) => { if (handle.hasPointerCapture(event.pointerId)) resize(innerWidth - event.clientX); });
  handle.addEventListener('lostpointercapture', () => { document.documentElement.classList.remove('dev-drag'); devSave(); });
  handle.addEventListener('keydown', (event) => {
    const step = { ArrowLeft: 16, ArrowRight: -16 }[event.key];
    if (!step) return;
    event.preventDefault();
    resize(dev.width + step);
    devSave();
  });
  document.querySelector('.dev-tabs').addEventListener('keydown', (event) => { // 탭 줄에서 좌우 화살표로 옮긴다
    const step = { ArrowLeft: -1, ArrowRight: 1 }[event.key];
    if (!step) return;
    dev.tab = DEV_TABS[(DEV_TABS.indexOf(dev.tab) + step + DEV_TABS.length) % DEV_TABS.length];
    devApply();
    devSave();
    $(`tab-${dev.tab}`).focus();
  });
  document.addEventListener('keydown', (event) => {
    if (event.key === 'Escape' && dev.open && !dev.wide.matches) {
      event.preventDefault();
      devSet(false);
    }
  });
}

async function loadDemoSetup() {
  const result = await api('GET', '/demo/setup.json', undefined, guest);
  if (result.status !== 200 || !result.json) return;
  for (const field of ['first', 'normal', 'exhibition']) {
    const input = $(`${field}-id`);
    const value = result.json[field];
    if (!Number.isSafeInteger(value) || value <= 0) continue;
    if (field !== 'exhibition') couponSeeds[field] = value;
    if (!input.value) input.value = value;
  }
}

const params = new URLSearchParams(location.search);
const latestCoupon = createdCoupons.at(-1);
const firstTemplateId = params.get('first') || latestCoupon?.templateId;
if (firstTemplateId) $('first-id').value = firstTemplateId;
if (Number.isInteger(latestCoupon?.maxIssueCount) && latestCoupon.maxIssueCount > 0) {
  $('first-quantity').value = latestCoupon.maxIssueCount;
}
if (params.get('normal')) $('normal-id').value = params.get('normal');
if (params.get('exhibition')) $('exhibition-id').value = params.get('exhibition');
const demoSetup = loadDemoSetup();
devInit();
renderUser();
route();
