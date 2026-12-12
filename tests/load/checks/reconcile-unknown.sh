#!/usr/bin/env bash
# 모의 PG의 승인 지연을 3초로 두고 PAYING N건을 확인한 뒤 주문 서버만 재시작합니다.
# 모의 PG 장부는 유지됩니다. 승인된 건은 조회로 복구하고 전송되지 않은 건만 조건을 확인해 다시 보냅니다.
# 두 대기 시간을 5초로 단축합니다. 여러 회차가 걸릴 수 있으며 재전송 상한은 시도 생성 후 10분입니다.
source "$(dirname "$0")/lib.sh"
TAG=${1:-reconcile-unknown}; N=${2:-200}
D=$OUT/$TAG; mkdir -p $D
trap all_down EXIT
infra_up
PG_LATENCY=3s apps_up --commerce.paying-reconcile-after=5s --commerce.unknown-reconcile-after=5s || exit 1
# apps_up이 이미 order를 띄움(지연 3초). 기동 확인 후 시드
k6 run -q -e ORDER=http://localhost:$OP -e USER=http://localhost:$UP -e ADMIN_EMAIL=$ADMIN_EMAIL -e SALT=$RANDOM -e N=$N $HERE/reconcile-unknown.js > $D/k6.txt 2>&1 &
K6PID=$!
# PAYING N건이 쌓이면(승인 요청이 PG 대기 중) order 를 죽임. 시드(setup)가 끝나 승인이 나가기를 기다림
until [ "$(q -e "SELECT COUNT(*) FROM order_db.payment_attempts WHERE status = 'PAYING'")" -ge "$N" ]; do
  kill -0 $K6PID 2>/dev/null || { echo "k6가 먼저 끝남"; cat $D/k6.txt | tail -20; exit 1; }
  sleep 0.1
done
stop_app order; kill $K6PID 2>/dev/null
q -e "SELECT status, COUNT(*) FROM order_db.payment_attempts GROUP BY status" > $D/before-restart.txt
cat $D/before-restart.txt
sleep 6 # 시험용 대기 시간 5초를 넘깁니다.
date +%s.%N > $D/restart-at
order_up --commerce.paying-reconcile-after=5s --commerce.unknown-reconcile-after=5s
( while true; do
    echo "$(python3 -c 'import time; print(f"{time.time():.2f}")') $(q -e "SELECT status, COUNT(*) FROM order_db.payment_attempts GROUP BY status" | tr '\t\n' ': ')"
    sleep 0.25
  done >> $D/series.txt ) &
echo $! > $RUN/sampler.pid
until [ "$(q -e "SELECT COUNT(*) FROM order_db.payment_attempts WHERE status IN ('PAYING','UNKNOWN')")" = "0" ]; do sleep 1; done
sleep 2; kill $(cat $RUN/sampler.pid) 2>/dev/null
q -e "SELECT status, COUNT(*) FROM order_db.payment_attempts GROUP BY status" > $D/after.txt
q -e "SELECT o.status, COUNT(*) FROM order_db.orders o GROUP BY o.status" >> $D/after.txt
python3 $HERE/reconcile-unknown-summary.py $D $N > $D/summary.txt
cat $D/summary.txt $D/after.txt
grep -E "reconcile|ALERT" $RUN/order.log | cut -c1-200 | head -5
