// 반영 지연(M4): 운영자 편집·철회가 커밋된 뒤 두 display 인스턴스가 새 값을 낼 때까지의 시간을 잽니다(직접 폴링, 20ms 간격).
// 실행: k6 run -e USER=http://localhost:18083 -e ADMIN_EMAIL=admin@load.test -e ADMIN_PASSWORD=load-test-1234 -e ADMIN=http://localhost:8085 -e ID=1 [-e ROUNDS=100] tests/load/display/display-lag.js
// edit_visible_ms: PUT 응답 뒤 두 인스턴스가 모두 새 version을 200으로 낼 때까지, withdraw_visible_ms: withdraw 응답 뒤 두 인스턴스가 모두 404가 될 때까지
// post_withdraw_200: 두 인스턴스가 404를 낸 뒤 다시 200을 낸 횟수(0이어야 합니다). 한 VU가 순서대로 돌립니다.
import http from 'k6/http';
import { sleep } from 'k6';
import { Counter, Trend } from 'k6/metrics';

const DISPLAYS = (__ENV.DISPLAYS || 'http://localhost:8085,http://localhost:8185').split(',');
const ADMIN = __ENV.ADMIN || DISPLAYS[0];
const ID = +(__ENV.ID || 1);
const ROUNDS = +(__ENV.ROUNDS || 100);
const editVisible = new Trend('edit_visible_ms', true);
const withdrawVisible = new Trend('withdraw_visible_ms', true);
const postWithdraw200 = new Counter('post_withdraw_200');
const timeouts = new Counter('lag_timeouts');

export const options = {
  scenarios: { lag: { executor: 'per-vu-iterations', vus: 1, iterations: 1, maxDuration: '20m' } },
  summaryTrendStats: ['avg', 'p(95)', 'p(99)', 'max'],
  thresholds: { edit_visible_ms: ['p(99)<5000'], withdraw_visible_ms: ['p(99)<3000', 'max<3500'], post_withdraw_200: ['count==0'] },
};

export function setup() {
  const login = http.post(`${__ENV.USER}/api/v1/auth/tokens`, JSON.stringify({ email: __ENV.ADMIN_EMAIL, password: __ENV.ADMIN_PASSWORD }), { headers: { 'Content-Type': 'application/json' } });
  if (login.status !== 200) throw new Error(`관리자 로그인 실패: ${login.status}`);
  return { token: login.json('accessToken') };
}

function admin(token) {
  return { headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` } };
}

function sectionsOf(page, productIds) {
  return page.sections.map((section, index) => ({
    title: section.title, type: 'PRODUCT_LIST', selectionType: 'MANUAL', sortOrder: index, status: 'PUBLISHED',
    startAt: section.startAt, endAt: section.endAt, productIds: index === 0 ? productIds : section.productIds,
  }));
}

function waitFor(predicate, limitMs) {
  const startedAt = Date.now();
  while (Date.now() - startedAt < limitMs) {
    if (DISPLAYS.every((base) => predicate(http.get(`${base}/api/v1/display/exhibitions/${ID}`)))) {
      return Date.now() - startedAt;
    }
    sleep(0.02);
  }
  timeouts.add(1);
  return limitMs;
}

export default function (data) {
  const options = admin(data.token);
  let removed = null;
  for (let round = 0; round < ROUNDS; round++) {
    const page = http.get(`${ADMIN}/api/v1/display/admin/exhibitions/${ID}`, options).json();
    const ids = page.sections[0].productIds;
    let changed;
    if (removed === null) {
      removed = ids[ids.length - 1];
      changed = ids.slice(0, ids.length - 1);
    } else {
      changed = ids.concat([removed]);
      removed = null;
    }
    const body = { expectedVersion: page.version, title: page.title, startAt: page.startAt, endAt: page.endAt, sections: sectionsOf(page, changed) };
    const replaced = http.put(`${ADMIN}/api/v1/display/admin/exhibitions/${ID}`, JSON.stringify(body), options);
    if (replaced.status === 200) {
      const version = replaced.json('version');
      editVisible.add(waitFor((response) => response.status === 200 && response.json('version') >= version, 15000));
    }
  }
  for (let round = 0; round < ROUNDS; round++) {
    const withdrawn = http.post(`${ADMIN}/api/v1/display/admin/exhibitions/${ID}/withdraw`, null, options);
    if (withdrawn.status === 200) {
      withdrawVisible.add(waitFor((response) => response.status === 404, 15000));
      for (let probe = 0; probe < 10; probe++) {
        DISPLAYS.forEach((base) => {
          if (http.get(`${base}/api/v1/display/exhibitions/${ID}`).status === 200) {
            postWithdraw200.add(1);
          }
        });
      }
    }
    const current = http.get(`${ADMIN}/api/v1/display/admin/exhibitions/${ID}`, options).json();
    http.post(`${ADMIN}/api/v1/display/admin/exhibitions/${ID}/publish`, JSON.stringify({ expectedVersion: current.version }), options);
    waitFor((response) => response.status === 200, 15000);
  }
}
