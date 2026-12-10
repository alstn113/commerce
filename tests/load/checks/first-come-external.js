import http from 'k6/http';
import exec from 'k6/execution';
import { sleep } from 'k6';
import { SharedArray } from 'k6/data';
import { Counter, Trend } from 'k6/metrics';

const tokens = new SharedArray('users', () => open('/run-input/tokens.txt').trim().split('\n'));
const rate = Number(__ENV.RATE);
const duration = Number(__ENV.DURATION_SECONDS);
const entries = __ENV.ENTRY_URL.split(',');
const accepted = new Counter('accepted');
const firstSent = new Trend('request_start_unix_ms');
const responses = new Counter('response_status');
const ackLatency = new Trend('ack_ms', true);
const visibleLatency = new Trend('accepted_to_visible_ms', true);
const censored = new Counter('result_not_seen');

export const options = {
  scenarios: {
    application: {
      executor: 'constant-arrival-rate',
      rate,
      timeUnit: '1s',
      duration: `${duration}s`,
      preAllocatedVUs: 700,
      gracefulStop: '100s',
    },
  },
  summaryTrendStats: ['min', 'med', 'p(95)', 'p(99)', 'max'],
};

export default function () {
  const user = exec.scenario.iterationInTest;
  if (user >= tokens.length) return;
  const entry = entries[user % entries.length];
  const params = { headers: { Authorization: `Bearer ${tokens[user]}` }, timeout: '8s' };
  firstSent.add(Date.now());
  const response = http.post(entry, null, params);
  responses.add(1, { status: String(response.status) });
  if (response.status !== 202) return;
  accepted.add(1);
  ackLatency.add(response.timings.duration);

  // 조회 부하가 기준 발급 경로를 바꾸지 않도록 약 1%만 관측한다.
  if (user % 97 !== 0) return;
  const acceptedAt = Date.now();
  const deadline = acceptedAt + 90_000;
  sleep(0.2 + user % 301 / 1000);
  let gapSeconds = 0.5;
  while (Date.now() < deadline) {
    const view = http.get(`${entry}/me`, params);
    if (view.status === 200 && view.json('status') === 'ISSUED') {
      visibleLatency.add(Date.now() - acceptedAt);
      return;
    }
    sleep(gapSeconds);
    gapSeconds = Math.min(gapSeconds * 2, 5);
  }
  censored.add(1);
}

export function handleSummary(data) {
  return { '/run-input/k6-summary.json': JSON.stringify(data, null, 2) + '\n' };
}
