// 전시 조회(GET /api/v1/display/exhibitions/{id})를 초당 RATE번 읽습니다. display 두 대를 번갈아 직접 부릅니다(gateway 경유 아님).
// 실행: k6 run -e RATE=500 -e DUR=60s -e PATTERN=uniform|single|hot [-e PAGES=20 -e FIRST=1 -e HOT=0.9 -e P99=50 -e ERR=0.001] tests/load/display/display.js
//   uniform = 지면 PAGES개를 고르게, single = 지면 한 개(FIRST), hot = 한 개에 HOT 비율 + 나머지 고르게
//   T0 = 시작 시각(epoch ms)을 주면 시작 뒤 초별 실패 수(fail_s0~fail_s29)를 셉니다(콜드·재시작 시험).
// popular/popular.js처럼 constant-arrival-rate만 가져왔고 임계값은 121의 10절 합격선입니다. 노트북 값이라 자릿수와 방향만 봅니다.
import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const DISPLAYS = (__ENV.DISPLAYS || 'http://localhost:8085,http://localhost:8185').split(',');
const PAGES = +(__ENV.PAGES || 20);
const FIRST = +(__ENV.FIRST || 1);
const PATTERN = __ENV.PATTERN || 'uniform';
const HOT = +(__ENV.HOT || 0.9);
const T0 = +(__ENV.T0 || 0);
const unavailable = new Counter('display_unavailable');
const notFound = new Counter('display_not_found');
const failBySecond = [];
for (let second = 0; second < 30; second++) {
  failBySecond.push(new Counter(`fail_s${second}`));
}

export const options = {
  discardResponseBodies: true,
  scenarios: {
    display: {
      executor: 'constant-arrival-rate', rate: +(__ENV.RATE || 500), timeUnit: '1s',
      duration: __ENV.DUR || '60s', preAllocatedVUs: +(__ENV.VUS || 200), maxVUs: +(__ENV.MAXVUS || 3000),
    },
  },
  thresholds: {
    http_req_duration: [`p(99)<${__ENV.P99 || 50}`],
    http_req_failed: [`rate<${__ENV.ERR || 0.001}`],
  },
  summaryTrendStats: ['avg', 'p(95)', 'p(99)', 'max'],
};

function pick() {
  if (PATTERN === 'single') {
    return FIRST;
  }
  if (PATTERN === 'hot' && Math.random() < HOT) {
    return FIRST;
  }
  return FIRST + Math.floor(Math.random() * PAGES);
}

export default function () {
  const base = DISPLAYS[__ITER % DISPLAYS.length];
  const response = http.get(`${base}/api/v1/display/exhibitions/${pick()}`);
  if (response.status === 503) {
    unavailable.add(1);
  }
  if (response.status === 404) {
    notFound.add(1);
  }
  const ok = response.status === 200;
  check(response, { ok: () => ok });
  if (!ok && T0 > 0) {
    const second = Math.min(29, Math.max(0, Math.floor((Date.now() - T0) / 1000)));
    failBySecond[second].add(1);
  }
}
