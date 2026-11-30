// 검색 측정: catalog 검색(GET /api/v1/catalog/search)과 DB 기준선(order 내부 GET /internal/v1/products/search)을 같은 낱말·도착률로 잰다.
// 전제: tests/load/search/seed-products.sql로 시드를 넣었고, order·OpenSearch(nori 이미지)·Kafka가 떠 있어야 합니다.
//   catalog는 java -jar services/catalog/app/build/libs/catalog-service.jar --spring.profiles.active=local --catalog.order.base-url=http://localhost:18080
//   --catalog.indexing.scheduled-reindex-enabled=true --catalog.indexing.scheduled-reindex-initial-delay=5s 로 띄우면 5초 뒤 전체 재색인을 한 번 돌립니다
//   (끝나면 --catalog.indexing.scheduled-reindex-enabled 없이 다시 띄우세요. 색인 건수는 `curl -s localhost:9200/_cat/count/products`로 확인).
// 실행 예:
//   k6 run -e TARGET=catalog -e CLASS=common -e RATE=100 tests/load/search/search.js
//   k6 run -e TARGET=db_like -e CLASS=absent -e RATE=20 -e TOKEN=local-internal-service-token tests/load/search/search.js
//   TARGET: catalog | db_like | db_fulltext   CLASS: common(노트북) | mid(우산) | rare(칼림바) | absent(없는 낱말)
//   RATE(초당 요청, 기본 50) DUR(기본 60s) CATALOG(기본 http://localhost:8084) ORDER(기본 http://localhost:8080) TOKEN(order 내부 토큰)
// 같은 설정끼리도 두 배 흔들리므로 같은 시간대에 번갈아 3번 재고 시작 부하를 기록합니다. 노트북 값은 자릿수만 봅니다(측정은 S4).
import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const TARGET = __ENV.TARGET || 'catalog';
const CLASS = __ENV.CLASS || 'common';
const CATALOG = __ENV.CATALOG || 'http://localhost:8084';
const ORDER = __ENV.ORDER || 'http://localhost:8080';
const TOKEN = __ENV.TOKEN || 'local-internal-service-token';
const WORDS = { common: '노트북', mid: '우산', rare: '칼림바', absent: '존재하지않는낱말' };
const degraded = new Counter('search_degraded');
const unverified = new Counter('search_unverified');
const unavailable = new Counter('search_unavailable');

export const options = {
  scenarios: {
    search: {
      executor: 'constant-arrival-rate', rate: +(__ENV.RATE || 50), timeUnit: '1s',
      duration: __ENV.DUR || '60s', preAllocatedVUs: 100, maxVUs: 1000,
    },
  },
  thresholds: TARGET === 'catalog' ? { http_req_duration: ['p(99)<300'] } : {},
  summaryTrendStats: ['avg', 'p(50)', 'p(95)', 'p(99)', 'max'],
};

const keyword = encodeURIComponent(WORDS[CLASS]);

export default function () {
  if (TARGET === 'catalog') {
    const r = http.get(`${CATALOG}/api/v1/catalog/search?q=${keyword}&size=20`);
    if (r.status === 503) unavailable.add(1);
    if (r.status === 200) {
      const body = r.json();
      if (body.degraded) degraded.add(1);
      if (body.confirmation !== 'CONFIRMED') unverified.add(1);
    }
    check(r, { ok: (x) => x.status === 200 });
    return;
  }
  const strategy = TARGET === 'db_like' ? 'LIKE' : 'FULLTEXT';
  const r = http.get(`${ORDER}/internal/v1/products/search?q=${keyword}&size=20&strategy=${strategy}`,
    { headers: { 'X-Internal-Service-Token': TOKEN } });
  if (r.status === 503) unavailable.add(1);
  check(r, { ok: (x) => x.status === 200 });
}
