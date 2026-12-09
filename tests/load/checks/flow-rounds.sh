#!/usr/bin/env bash
# 결제 흐름 한 판 시험(옛 E1·E2): checkout/flow.js를 초당 RATE로 30초 한 판. 판마다 새 인프라·앱. 사용: flow-rounds.sh 태그 RATE HOT [order 추가 실행 인수...]
# 예) flow-rounds.sh rate200 200 0 / flow-rounds.sh pool10-rate400 400 0 --spring.datasource.hikari.maximum-pool-size=10
source "$(dirname "$0")/lib.sh"
TAG=$1; RATE=$2; HOT=$3; shift 3
D=$OUT/$TAG; mkdir -p $D; : > $D/samples.txt
trap all_down EXIT
infra_up; apps_up "$@" || exit 1
sampler $OM $D/samples.txt
sleep 12 # 요청이 없는 구간(스케줄러·릴레이만 도는 기준선)
date +%s > $D/idle-end
uptime > $D/load-start.txt
k6 run -q $K6ENV -e SMOKE=1 -e SALT=$RANDOM -e TEMPLATES=1 $FLOW > $D/smoke.txt 2>&1 || { echo "결제 1회 확인 실패"; exit 1; }
# 워밍업(JIT·연결 풀): 처음부터 높은 부하를 주면 쿠폰 예약이 3초를 넘겨 서킷이 열려 판 전체가 503이 됨(첫 시도에서 확인)
k6 run -q $K6ENV -e RATE=100 -e DUR=30s -e SALT=$RANDOM $FLOW > $D/warmup.txt 2>&1
grep -E "step_fail|paid" $D/warmup.txt
sleep 5
date +%s > $D/main-start
k6 run -q $K6ENV -e RATE=$RATE -e HOT=$HOT -e SALT=$RANDOM --summary-export $D/k6.json $FLOW > $D/k6.txt 2>&1
sleep 6
curl -s localhost:$OP/dev/consistency > $D/consistency.json
q -e "SELECT 'event_status', status, COUNT(*) FROM order_db.order_outbox_events GROUP BY status" > $D/events.txt
python3 $HERE/summarize.py $D/samples.txt $(cat $D/idle-end) $(cat $D/main-start) > $D/summary.txt
python3 - $D/k6.json >> $D/summary.txt <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))['metrics']
g = lambda m, k: d.get(m, {}).get(k)
print(f"k6: 반복 {g('iterations','count')}회 = {g('iterations','rate'):.1f}/초, 결제 완료 {g('paid','count')}, 드롭 {g('dropped_iterations','count')}, 실패 {g('step_fail','count')}")
for s in ('step_checkout', 'step_order', 'step_confirm'):
    print(f"  {s}: avg {g(s,'avg'):.0f}ms p95 {g(s,'p(95)'):.0f}ms p99 {g(s,'p(99)'):.0f}ms")
PY
cat $D/summary.txt $D/load-start.txt $D/consistency.json
