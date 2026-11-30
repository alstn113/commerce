// 선착순 쿠폰 응모(옛 E4). 사용자 한 명이 한 번씩 초당 RATE로 DUR 동안 응모(대기열 끔). 토큰은 first-come-coupon.sh가 미리 만들어 파일로 줌.
import http from 'k6/http';
import exec from 'k6/execution';
import { SharedArray } from 'k6/data';
import { Counter } from 'k6/metrics';

const C = __ENV.COUPON || 'http://localhost:18081';
const TEMPLATE = __ENV.TEMPLATE;
const tokens = new SharedArray('tokens', () => open(__ENV.TOKENS).split('\n').filter((line) => line.length > 0));
const accepted = new Counter('accepted');
const other = new Counter('other_status');

export const options = {
  scenarios: {
    enter: {
      executor: 'constant-arrival-rate', rate: +(__ENV.RATE || 500), timeUnit: '1s', duration: __ENV.DUR || '20s',
      preAllocatedVUs: 200, maxVUs: 1500,
    },
  },
  summaryTrendStats: ['avg', 'p(95)', 'p(99)', 'max'],
};

export default function () {
  const index = exec.scenario.iterationInTest;
  if (index >= tokens.length) return;
  const r = http.post(`${C}/api/v1/coupon-templates/${TEMPLATE}/entries`, null,
    { headers: { Authorization: `Bearer ${tokens[index]}` }, timeout: '10s' });
  if (r.status === 202) accepted.add(1); else other.add(1, { status: `${r.status}` });
}
