// 인기 상품 조회(GET /api/v1/catalog/popular)를 초당 RATE번 읽습니다. 기본 1,000 req/s [가정: 인기 TOP 조회 피크] 30초.
// 실행: k6 run -e CATALOG=http://localhost:8084 [-e RATE=1000 -e DUR=30s -e LIMIT=20] tests/load/popular/popular.js
// 전제: catalog(role all 또는 api+worker)와 랭킹 전용 Redis·Kafka·order가 떠 있고 첫 재구축이 끝나 스냅샷이 있어야 합니다.
// 같은 시각에 Redis 명령 수를 보려면 전·후로 `valkey-cli -p 6380 INFO commandstats | grep -E 'hgetall|evalsha|zunionstore'`를 비교합니다.
// 측정값은 노트북 값이라 운영 처리량이 아니고 자릿수만 봅니다(S4에서 측정).
import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const C = __ENV.CATALOG || 'http://localhost:8084';
const LIMIT = +(__ENV.LIMIT || 20);
const unavailable = new Counter('popular_unavailable');

export const options = {
  scenarios: {
    popular: {
      executor: 'constant-arrival-rate', rate: +(__ENV.RATE || 1000), timeUnit: '1s',
      duration: __ENV.DUR || '30s', preAllocatedVUs: 200, maxVUs: 1000,
    },
  },
  thresholds: { http_req_duration: ['p(99)<50'], http_req_failed: ['rate<0.01'] },
  summaryTrendStats: ['avg', 'p(95)', 'p(99)', 'max'],
};

export function setup() {
  const r = http.get(`${C}/api/v1/catalog/popular?limit=${LIMIT}`);
  if (r.status !== 200) throw new Error(`스냅샷이 아직 없습니다: ${r.status} (재구축이 끝난 뒤 다시 시도하세요)`);
}

export default function () {
  const r = http.get(`${C}/api/v1/catalog/popular?limit=${LIMIT}`);
  if (r.status === 503) unavailable.add(1);
  check(r, { ok: (x) => x.status === 200 });
}
