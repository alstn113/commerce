// OpenSearch 직접 질의 측정: catalog 검색 어댑터가 보내는 것과 같은 질의(multi_match name^3·name.keyword^5, AND, 정렬 _score·productId,
// 인덱스 별칭 products-visible, size 20, 요청 캐시 끔)를 보내 서버 측 took과 클라이언트 측 왕복 시간을 함께 잰다.
// 실행: k6 run -e OPENSEARCH=http://localhost:9210 -e CLASS=common [-e ITER=250 | -e RATE=100 -e DUR=30s] tests/load/search/opensearch-direct.js
//   CLASS: common | mid | rare | absent | all(전부 섞음)   ITER: 한 VU가 순서대로 보내는 횟수(기본 250, RATE가 없을 때)
// RATE를 주면 초당 RATE번 도착률로 DUR 동안 보낸다. 노트북 값이라 자릿수만 봅니다.
import http from 'k6/http';
import { check } from 'k6';
import { Trend } from 'k6/metrics';

const OPENSEARCH = __ENV.OPENSEARCH || 'http://localhost:9200';
const CLASS = __ENV.CLASS || 'common';
const WORDS = {
  common: ['노트북', '스마트워치', '무선이어폰', '키보드', '마우스'],
  mid: ['우산', '장갑', '목도리', '양말', '니트'],
  rare: ['칼림바', '아르페지오', '우쿨렐레', '하모니카', '오카리나'],
  absent: ['존재하지않는낱말', '없는상품이름', '미등록브랜드'],
};
const words = CLASS === 'all' ? [].concat(WORDS.common, WORDS.mid, WORDS.rare, WORDS.absent) : WORDS[CLASS];
const took = new Trend('opensearch_took_ms', true);

const scenario = __ENV.RATE
  ? { executor: 'constant-arrival-rate', rate: +__ENV.RATE, timeUnit: '1s', duration: __ENV.DUR || '30s',
      preAllocatedVUs: 50, maxVUs: 500 }
  : { executor: 'per-vu-iterations', vus: 1, iterations: +(__ENV.ITER || 250), maxDuration: '10m' };

export const options = {
  scenarios: { direct: scenario },
  summaryTrendStats: ['avg', 'p(50)', 'p(95)', 'p(99)', 'max'],
};

export default function () {
  const keyword = words[__ITER % words.length];
  const body = JSON.stringify({
    query: { bool: { must: [{ multi_match: { query: keyword, fields: ['name^3', 'name.keyword^5'], operator: 'and' } }] } },
    sort: [{ _score: { order: 'desc' } }, { productId: { order: 'asc' } }],
    size: 20,
    track_total_hits: false,
    _source: ['productId', 'name', 'category', 'price'],
  });
  const response = http.post(`${OPENSEARCH}/products-visible/_search?request_cache=false`, body,
    { headers: { 'Content-Type': 'application/json' } });
  check(response, { ok: (r) => r.status === 200 });
  if (response.status === 200) {
    took.add(response.json().took);
  }
}
