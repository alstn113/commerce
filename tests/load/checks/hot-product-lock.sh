#!/usr/bin/env bash
# 핫 상품 행 잠금 시간(옛 E3): 상품 1개(HOT=1)에 초당 300 요청 30초. 주문 트랜잭션에서 상품 행 FOR UPDATE 가 끝난 시점 → 커밋 끝까지(= 상품 행 잠금 보유 시간)를
# MySQL performance_schema(트랜잭션·문장 이력)로 잰다. 앱 코드·로그는 건드리지 않음. 이력은 부하 중 6초만 켜서 링이 넘치지 않게 함.
source "$(dirname "$0")/lib.sh"
TAG=${1:-hot-product-lock-rate150}; RATE=${2:-150}
D=$OUT/$TAG; mkdir -p $D; : > $D/samples.txt
trap all_down EXIT
infra_up --performance-schema-events-statements-history-long-size=300000 --performance-schema-events-transactions-history-long-size=100000
apps_up || exit 1
sampler $OM $D/samples.txt
sleep 12; date +%s > $D/idle-end; uptime > $D/load-start.txt
k6 run -q $K6ENV -e SMOKE=1 -e SALT=$RANDOM -e TEMPLATES=1 $FLOW > $D/smoke.txt 2>&1 || { echo "결제 1회 확인 실패"; exit 1; }
k6 run -q $K6ENV -e RATE=100 -e DUR=30s -e SALT=$RANDOM $FLOW > $D/warmup.txt 2>&1; grep -E "step_fail|paid" $D/warmup.txt
sleep 5
confirms() { curl -s localhost:$OM/actuator/prometheus | grep 'http_server_requests_seconds_count.*confirm' | grep '200' | awk '{s+=$2} END {print s+0}'; }
orders() { curl -s localhost:$OM/actuator/prometheus | grep 'http_server_requests_seconds_count.*uri="/api/v1/checkouts/{checkoutId}/orders"' | grep 'status="200"' | awk '{s+=$2} END {print s+0}'; }
O0=$(orders); date +%s > $D/main-start
k6 run -q $K6ENV -e RATE=$RATE -e HOT=1 -e SALT=$RANDOM --summary-export $D/k6.json $FLOW > $D/k6.txt 2>&1 &
K6PID=$!
for _ in $(seq 1 240); do [ $(( $(orders) - O0 )) -ge 800 ] && break; sleep 0.5; done # 안전장치: 최대 120초
q -e "UPDATE performance_schema.setup_instruments SET ENABLED='YES', TIMED='YES' WHERE NAME LIKE 'statement/%' OR NAME = 'transaction';
      UPDATE performance_schema.setup_consumers SET ENABLED='YES' WHERE NAME IN ('events_statements_history_long','events_transactions_history_long');"
sleep 6
q -e "UPDATE performance_schema.setup_consumers SET ENABLED='NO' WHERE NAME IN ('events_statements_history_long','events_transactions_history_long');"
wait $K6PID
sleep 5
q -e "
WITH h AS (
  SELECT t.TIMER_WAIT/1e9 AS trx_ms, (t.TIMER_END - s.TIMER_END)/1e9 AS hold_ms, s.TIMER_WAIT/1e9 AS lock_stmt_ms
  FROM performance_schema.events_statements_history_long s
  JOIN performance_schema.events_transactions_history_long t ON t.THREAD_ID = s.THREAD_ID AND t.EVENT_ID = s.NESTING_EVENT_ID
  WHERE s.CURRENT_SCHEMA = 'order_db' AND LOWER(s.SQL_TEXT) LIKE '%from products%' AND LOWER(s.SQL_TEXT) LIKE '%for update%'),
r AS (SELECT *, ROW_NUMBER() OVER (ORDER BY hold_ms) rn, COUNT(*) OVER () cnt FROM h)
SELECT 'hold_ms(FOR UPDATE 끝~커밋 끝)', MAX(cnt), ROUND(AVG(hold_ms),2), ROUND(MIN(hold_ms),2),
  ROUND(MAX(CASE WHEN rn = CEIL(cnt*0.5) THEN hold_ms END),2), ROUND(MAX(CASE WHEN rn = CEIL(cnt*0.9) THEN hold_ms END),2), ROUND(MAX(CASE WHEN rn = CEIL(cnt*0.99) THEN hold_ms END),2)
FROM r
UNION ALL SELECT 'trx_ms(트랜잭션 시작~커밋)', MAX(cnt), ROUND(AVG(trx_ms),2), ROUND(MIN(trx_ms),2), NULL, NULL, NULL FROM r
UNION ALL SELECT 'lock_stmt_ms(FOR UPDATE 문장, 대기 포함)', MAX(cnt), ROUND(AVG(lock_stmt_ms),2), ROUND(MIN(lock_stmt_ms),2), NULL, NULL, NULL FROM r;" > $D/hold.txt
echo "열: 이름 / 표본수 / 평균 / 최소 / 중앙값 / p90 / p99 (ms)" > $D/hold-header.txt
# 같은 구간 문장별 평균(상위): 어느 문장이 시간을 쓰는지
q -e "SELECT LEFT(DIGEST_TEXT, 90), COUNT_STAR, ROUND(AVG_TIMER_WAIT/1e9,2) FROM performance_schema.events_statements_summary_by_digest WHERE SCHEMA_NAME='order_db' AND COUNT_STAR > 300 ORDER BY SUM_TIMER_WAIT DESC LIMIT 12;" > $D/top-digests.txt
python3 $HERE/summarize.py $D/samples.txt $(cat $D/idle-end) $(cat $D/main-start) > $D/summary.txt
python3 - $D/k6.json >> $D/summary.txt <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))['metrics']
g = lambda m, k: d.get(m, {}).get(k)
print(f"k6: 반복 {g('iterations','count')}회 = {g('iterations','rate'):.1f}/초, 결제 완료 {g('paid','count')}, 드롭 {g('dropped_iterations','count')}, 실패 {g('step_fail','count')}")
for s in ('step_checkout', 'step_order', 'step_confirm'):
    print(f"  {s}: avg {g(s,'avg'):.0f}ms p95 {g(s,'p(95)'):.0f}ms p99 {g(s,'p(99)'):.0f}ms")
PY
curl -s localhost:$OP/dev/consistency > $D/consistency.json
cat $D/hold-header.txt $D/hold.txt $D/top-digests.txt $D/summary.txt $D/load-start.txt $D/consistency.json
