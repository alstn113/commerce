// 결과 불명 대사 시험(옛 E6)의 시드: 사용자 N명을 가입·로그인해 주문서 → 결제하기(주문 + 결제 준비) → 가짜 PG 인증(authenticate)까지 해 두고, 본 시나리오에서 N건 승인(confirm)을 한꺼번에 보낸다.
// 가짜 PG 지연을 길게(3초) 준 앱에 보내면 승인 시작(PAYING)이 커밋된 채 PG 응답을 기다리는 상태가 N건 생긴다(reconcile-unknown.sh가 이때 앱을 강제 종료).
import http from 'k6/http';
import { sleep } from 'k6';

const O = __ENV.ORDER, U = __ENV.USER;
const N = +(__ENV.N || 200);
const PASSWORD = 'load-test-1234';
const J = { headers: { 'Content-Type': 'application/json' }, timeout: '60s' };
const auth = (t) => ({ headers: { ...J.headers, Authorization: `Bearer ${t}` }, timeout: '60s' });

export const options = {
  scenarios: { confirm: { executor: 'per-vu-iterations', vus: N, iterations: 1, maxDuration: '90s' } },
  setupTimeout: '300s',
};

export function setup() {
  const admin = http.post(`${U}/api/v1/auth/tokens`, JSON.stringify({ email: __ENV.ADMIN_EMAIL, password: PASSWORD }), J).json('accessToken');
  const sku = http.post(`${O}/api/v1/products`, JSON.stringify({ name: `${N * 10}`, price: 10000, stock: N * 10 }), auth(admin)).json('skuIds')[0];
  const rows = [];
  for (let i = 0; i < N; i++) {
    const email = `e6u${i}-${__ENV.SALT}@load.test`;
    http.post(`${U}/api/v1/users`, JSON.stringify({ email, password: PASSWORD, name: 'u' }), J);
    const token = http.post(`${U}/api/v1/auth/tokens`, JSON.stringify({ email, password: PASSWORD }), J).json('accessToken');
    http.post(`${O}/api/v1/cart/items/${sku}`, JSON.stringify({ quantity: 1 }), auth(token));
    const checkout = http.post(`${O}/api/v1/checkouts`, JSON.stringify({ skuIds: [sku] }), auth(token));
    if (checkout.status !== 201) throw new Error(`checkout ${checkout.status} ${checkout.body}`);
    const prepared = http.post(`${O}/api/v1/checkouts/${checkout.json('checkoutId')}/orders`,
      JSON.stringify({ expectedAmount: checkout.json('payAmount') }), auth(token));
    if (prepared.status !== 200) throw new Error(`결제하기 ${prepared.status} ${prepared.body}`);
    const orderId = prepared.json('orderId'), attemptId = prepared.json('attemptId'), amount = prepared.json('amount');
    const paymentKey = http.post(`${O}/dev/toss/authenticate`, JSON.stringify({ orderId: attemptId, amount }), J).json('paymentKey');
    rows.push({ token, orderId, attemptId, amount, paymentKey });
  }
  return rows;
}

export default function (rows) {
  const r = rows[__VU - 1];
  http.post(`${O}/api/v1/orders/${r.orderId}/payments/confirm`,
    JSON.stringify({ paymentKey: r.paymentKey, paymentAttemptId: r.attemptId, amount: r.amount }), auth(r.token));
}
