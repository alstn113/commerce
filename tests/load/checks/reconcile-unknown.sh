#!/usr/bin/env bash
# 결과 불명(PAYING) 대사 처리 시간(옛 E6): 시도 N건을 대사(ReconcilePaymentsService)가 한 회차에 처리하는 시간. 가짜 PG 승인 지연 300ms.
# 만드는 법: ① 지연 3초로 앱을 띄워 승인 N건을 동시에 보냄 → PAYING 이 N건 커밋된 시점에 앱을 kill -9
#            ② 지연 300ms·reconcile-after 5s로 order 만 다시 띄움 → 가짜 PG 메모리가 비어서 조회는 즉시 null(가짜 조회엔 지연이 없음) → 대사가 승인(confirm)을 다시 보냄(300ms) → 건당 300ms+DB
# 외부 모의 PG를 쓰는 버전은 order가 재시작해도 승인 기록이 남아, 대사가 PG를 조회해 완료합니다. 아래 300ms 재승인 모형은 내장 PG를 쓰는 옛 버전의 조건입니다.
# 내장 PG 시험에서 대사는 건 단위 직렬(forEach)이라 한 회차 시간 ≈ N × (300ms + DB). 처리 중 PAYING 수를 0.25초 간격으로 기록.
source "$(dirname "$0")/lib.sh"
TAG=${1:-reconcile-unknown}; N=${2:-200}
D=$OUT/$TAG; mkdir -p $D
trap all_down EXIT
infra_up
PG_LATENCY=3s apps_up --commerce.reconcile-after=5s || exit 1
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
sleep 6 # reconcile-after 5s 가 지나게
date +%s.%N > $D/restart-at
PG_LATENCY=300ms order_up --commerce.reconcile-after=5s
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
