// 쿠폰 발급 → 장바구니 → 주문서(checkout) 만들기·쿠폰 고르기 → 결제하기(주문 + 쿠폰 예약 + 결제 준비) → 결제창 인증(가짜) → 승인(confirm) 한 바퀴를 초당 RATE번.
// 단계별 지연을 따로 재서 어느 단계가 먼저 무너지는지 봅니다. 노트북 측정값이라 운영 처리량이 아닙니다.
// 토큰: setup()에서 관리자로 로그인해 상품·템플릿을 만들고, VU마다 처음 쓰는 사용자를 가입·로그인해 토큰을 재사용합니다.
// SMOKE=1이면 결제 1회만 돌리고, 결제가 안 되면 실패로 끝납니다(측정 전에 먼저 돌림).
import http from 'k6/http';
import { check, fail as abort } from 'k6';
import { Trend, Counter } from 'k6/metrics';

const O = __ENV.ORDER || 'http://localhost:8080';
const C = __ENV.COUPON || 'http://localhost:8081';
const U = __ENV.USER || 'http://localhost:8083';
const HOT = __ENV.HOT === '1'; // 1이면 모든 주문이 상품 하나에 몰림(선착순 핫로우)
const SMOKE = __ENV.SMOKE === '1';
const TEMPLATES = +(__ENV.TEMPLATES || 100); // 사용자 한 명이 템플릿마다 한 장씩 받으므로, 이 수만큼 돌면 새 사용자로 바꿈
const PASSWORD = 'load-test-1234';

export const options = {
  scenarios: SMOKE
    ? { flow: { executor: 'shared-iterations', vus: 1, iterations: 1 } }
    : {
        flow: {
          executor: 'constant-arrival-rate', rate: +(__ENV.RATE || 50), timeUnit: '1s',
          duration: __ENV.DUR || '30s', preAllocatedVUs: 200, maxVUs: 2000,
        },
      },
  thresholds: SMOKE ? { paid: ['count==1'], step_fail: ['count==0'] } : {},
  setupTimeout: '120s',
  summaryTrendStats: ['avg', 'p(95)', 'p(99)', 'max'],
};

const step = {
  checkout: new Trend('step_checkout', true), // 주문서 만들기 + 쿠폰 고르기(쿠폰·재고를 잡지 않는 읽기·계산 단계)
  order: new Trend('step_order', true), // 결제하기: 주문 + 재고 차감 + 쿠폰 예약 + 결제 준비
  confirm: new Trend('step_confirm', true),
};
const fail = new Counter('step_fail');
const paid = new Counter('paid');
const J = { headers: { 'Content-Type': 'application/json' }, timeout: '35s' };

function auth(token) {
  return { headers: { ...J.headers, Authorization: `Bearer ${token}` }, timeout: J.timeout };
}

function login(email) {
  const r = http.post(`${U}/api/v1/auth/tokens`, JSON.stringify({ email, password: PASSWORD }), J);
  return r.status === 200 ? r.json('accessToken') : null;
}

export function setup() {
  const admin = login(__ENV.ADMIN_EMAIL || 'admin@load.test');
  if (!admin) abort('관리자 로그인 실패: checkout/run.sh up이 관리자 계정을 만들었는지 확인하세요');
  const A = auth(admin);
  const skus = [], templates = [];
  for (let i = 0; i < 20; i++) {
    // 상품 이름에 처음 재고를 적어 두면 /dev/consistency가 재고 대조에 씁니다(SKU마다 처음 재고가 같을 때는 ?initialStock=도 됩니다).
    const stock = +(__ENV.STOCK || 1000000); // 적은 재고 + HOT이면 "선착순 한정 재고"
    const r = http.post(`${O}/api/v1/products`, JSON.stringify({ name: `${stock}`, price: 10000, stock }), A);
    if (r.status !== 200) abort(`상품 생성 실패 ${r.status}`);
    skus.push(r.json('skuIds')[0]); // 장바구니·주문은 SKU 기준입니다. 상품은 SKU 하나(옵션 없음)로 만듭니다.
  }
  for (let i = 0; i < TEMPLATES; i++) {
    const r = http.post(`${C}/api/v1/coupon-templates`, JSON.stringify({
      name: 'load', discountType: 'FIXED', discountValue: 1000, minOrderAmount: 0, maxIssueCount: 10000000, validDays: 30,
    }), A);
    if (r.status !== 200) abort(`템플릿 생성 실패 ${r.status}`);
    templates.push(r.json('templateId'));
  }
  return { skus, templates };
}

const tokens = {}; // VU 안에서만 씀(사용자 칸 → 토큰)

function userToken(slot) {
  if (tokens[slot]) return tokens[slot];
  const email = `vu${__VU}-${slot}-${__ENV.SALT || 0}@load.test`;
  const r = http.post(`${U}/api/v1/users`, JSON.stringify({ email, password: PASSWORD, name: 'load' }), J);
  if (r.status !== 201) return null;
  tokens[slot] = login(email);
  return tokens[slot];
}

export default function (d) {
  const slot = Math.floor(__ITER / d.templates.length);
  const token = userToken(slot);
  if (!token) return fail.add(1, { step: 'user', status: 'register-or-login' });
  const T = auth(token);
  const sku = HOT ? d.skus[0] : d.skus[(__VU + __ITER) % d.skus.length];
  const t = d.templates[__ITER % d.templates.length];

  let r = http.post(`${C}/api/v1/coupon-templates/${t}/issue`, null, T);
  if (r.status !== 200) return fail.add(1, { step: 'issue', status: `${r.status}` });
  const couponId = r.json('userCouponId');

  http.post(`${O}/api/v1/cart/items/${sku}`, JSON.stringify({ quantity: 1 }), T);
  r = http.post(`${O}/api/v1/checkouts`, JSON.stringify({ skuIds: [sku] }), T);
  const took = r.timings.duration;
  if (r.status !== 201) return fail.add(1, { step: 'checkout', status: `${r.status}` });
  const checkoutId = r.json('checkoutId');
  r = http.put(`${O}/api/v1/checkouts/${checkoutId}/coupon`, JSON.stringify({ userCouponId: couponId }), T);
  step.checkout.add(took + r.timings.duration);
  if (r.status !== 200) return fail.add(1, { step: 'coupon', status: `${r.status}` });
  const payAmount = r.json('payAmount');

  r = http.post(`${O}/api/v1/checkouts/${checkoutId}/orders`, JSON.stringify({ expectedAmount: payAmount }), T);
  step.order.add(r.timings.duration);
  if (r.status !== 200) return fail.add(1, { step: 'order', status: `${r.status}` }); // 품절(409)도 여기
  const orderId = r.json('orderId'), attemptId = r.json('attemptId'), amount = r.json('amount');

  const pk = http.post(`${O}/dev/toss/authenticate`, JSON.stringify({ orderId: attemptId, amount }), J).json('paymentKey');
  r = http.post(`${O}/api/v1/orders/${orderId}/payments/confirm`,
    JSON.stringify({ paymentKey: pk, paymentAttemptId: attemptId, amount }), T);
  step.confirm.add(r.timings.duration);
  if (!check(r, { paid: (x) => x.status === 200 })) return fail.add(1, { step: 'confirm', status: `${r.status}` });
  paid.add(1);
}
