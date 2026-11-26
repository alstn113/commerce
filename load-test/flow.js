// 장바구니 → 주문 → 쿠폰 예약(prepare) → 결제창 인증(가짜) → 승인(confirm) 한 바퀴를 초당 RATE번.
// 단계별 지연을 따로 재서 어느 단계가 먼저 무너지는지 봅니다. 노트북 측정값이라 운영 처리량이 아닙니다.
import http from 'k6/http';
import { check } from 'k6';
import { Trend, Counter } from 'k6/metrics';

const O = __ENV.ORDER || 'http://localhost:8080';
const C = __ENV.COUPON || 'http://localhost:8081';
const HOT = __ENV.HOT === '1'; // 1이면 모든 주문이 상품 하나에 몰림(선착순 핫로우)

export const options = {
  scenarios: {
    flow: {
      executor: 'constant-arrival-rate', rate: +(__ENV.RATE || 50), timeUnit: '1s',
      duration: __ENV.DUR || '30s', preAllocatedVUs: 200, maxVUs: 2000,
    },
  },
  summaryTrendStats: ['avg', 'p(95)', 'p(99)', 'max'],
};

const step = {
  order: new Trend('step_order', true),
  prepare: new Trend('step_prepare', true),
  confirm: new Trend('step_confirm', true),
};
const fail = new Counter('step_fail');
const paid = new Counter('paid');
const J = { headers: { 'Content-Type': 'application/json' }, timeout: '35s' };

export function setup() {
  const products = [], templates = [];
  for (let i = 0; i < 20; i++) {
    // 상품 이름에 처음 재고를 적어 두면 /dev/consistency가 재고 대조에 씁니다.
    const stock = +(__ENV.STOCK || 1000000); // 적은 재고 + HOT이면 "선착순 한정 재고"
    products.push(http.post(`${O}/products`, JSON.stringify({ name: `${stock}`, price: 10000, stock }), J).json('productId'));
    templates.push(http.post(`${C}/coupon-templates`, JSON.stringify({
      name: 'load', discountType: 'FIXED', discountValue: 1000, minOrderAmount: 0, maxIssueCount: 10000000, validDays: 30,
    }), J).json('templateId'));
  }
  return { products, templates };
}

export default function (d) {
  const user = __VU * 1000000 + __ITER + (+(__ENV.SALT || 0)) * 1e9;
  const p = HOT ? d.products[0] : d.products[user % d.products.length];
  const t = d.templates[user % d.templates.length];

  let r = http.post(`${C}/coupon-templates/${t}/issue`, JSON.stringify({ userId: user }), J);
  if (r.status !== 200) return fail.add(1, { step: 'issue', status: `${r.status}` });
  const couponId = r.json('userCouponId');

  const U = { headers: { ...J.headers, 'X-User-Id': `${user}` }, timeout: J.timeout }; // 게이트웨이가 붙이는 사용자 헤더
  http.post(`${O}/cart/items/${p}`, JSON.stringify({ quantity: 1 }), U);
  r = http.post(`${O}/orders`, null, U);
  step.order.add(r.timings.duration);
  if (r.status !== 200) return fail.add(1, { step: 'order', status: `${r.status}` }); // 품절(409)도 여기
  const orderId = r.json('orderId');

  r = http.post(`${O}/orders/${orderId}/payments/prepare`, JSON.stringify({ userCouponId: couponId }), U);
  step.prepare.add(r.timings.duration);
  if (r.status !== 200) return fail.add(1, { step: 'prepare', status: `${r.status}` });
  const attemptId = r.json('attemptId'), amount = r.json('amount');

  const pk = http.post(`${O}/dev/toss/authenticate`, JSON.stringify({ orderId: attemptId, amount }), J).json('paymentKey');
  r = http.post(`${O}/orders/${orderId}/payments/confirm`,
    JSON.stringify({ paymentKey: pk, paymentAttemptId: attemptId, amount }), U);
  step.confirm.add(r.timings.duration);
  if (!check(r, { paid: (x) => x.status === 200 })) return fail.add(1, { step: 'confirm', status: `${r.status}` });
  paid.add(1);
}
