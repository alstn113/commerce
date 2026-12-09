#!/usr/bin/env bash
# 선착순 쿠폰 소비 상한(옛 E4). 응모 초당 500 요청 20초(대기열 끔) → 응모는 Valkey 판정 + Kafka ACK, 발급은 소비자가 처리(한 템플릿은 한 파티션에 발행).
# 사용자 USERS명을 미리 가입·로그인해 토큰 파일을 만들고(xargs 병렬), k6가 사용자마다 한 번씩 응모. 응모 끝난 뒤에도 소비자가 비울 때까지 1초마다 상태를 기록.
source "$(dirname "$0")/lib.sh"
TAG=${1:-first-come-coupon-rate500}; RATE=${2:-500}; DUR=${3:-20s}; USERS=${4:-10000}
D=$OUT/$TAG; mkdir -p $D
trap all_down EXIT
infra_up
$JDK/bin/java -Xms256m -Xmx256m -jar $APPS/user/$RUNNER/build/libs/user-service.jar $COMMON \
  --spring.datasource.url="$(printf "$URL" user_db)" --server.port=$UP --management.server.port=$UM > $RUN/user.log 2>&1 &
echo $! > $RUN/user.pid
until curl -sf -o /dev/null localhost:$UP/.well-known/jwks.json; do sleep 1; done
$JDK/bin/java -Xms512m -Xmx512m -jar $APPS/coupon/$RUNNER/build/libs/coupon-service.jar $COMMON $JWKS \
  --spring.datasource.url="$(printf "$URL" coupon_db)" --server.port=$CP --management.server.port=$CM > $RUN/coupon.log 2>&1 &
echo $! > $RUN/coupon.pid
until [ "$(curl -s -o /dev/null -w '%{http_code}' localhost:$CP/api/v1/users/me/coupons)" = 401 ]; do sleep 1; done
curl -s -o /dev/null -X POST localhost:$UP/api/v1/users -H 'Content-Type: application/json' -d "{\"email\":\"$ADMIN_EMAIL\",\"password\":\"$PASSWORD\",\"name\":\"admin\"}"
q -e "UPDATE user_db.users SET role = 'ADMIN' WHERE email = '$ADMIN_EMAIL'"
tok() { sed -E 's/.*"accessToken":"([^"]+)".*/\1/'; }
ADMIN=$(curl -s -X POST localhost:$UP/api/v1/auth/tokens -H 'Content-Type: application/json' -d "{\"email\":\"$ADMIN_EMAIL\",\"password\":\"$PASSWORD\"}" | tok)
TEMPLATE=$(curl -s -X POST localhost:$CP/api/v1/coupon-templates -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' \
  -d '{"name":"e4","discountType":"FIXED","discountValue":1000,"minOrderAmount":0,"maxIssueCount":1000000,"validDays":30,"firstCome":true}' | sed -E 's/.*"templateId":([0-9]+).*/\1/')
echo "template=$TEMPLATE" | tee $D/template.txt
# 사용자 가입·로그인(bcrypt 때문에 오래 걸림)
SALT=$RANDOM; export UP PASSWORD SALT
mkuser() { i=$1; e="e4u$i-$SALT@load.test"
  curl -s -o /dev/null -X POST localhost:$UP/api/v1/users -H 'Content-Type: application/json' -d "{\"email\":\"$e\",\"password\":\"$PASSWORD\",\"name\":\"u\"}"
  curl -s -X POST localhost:$UP/api/v1/auth/tokens -H 'Content-Type: application/json' -d "{\"email\":\"$e\",\"password\":\"$PASSWORD\"}" | sed -E 's/.*"accessToken":"([^"]+)".*/\1/'; echo; }
export -f mkuser
date +%s > $D/prep-start
seq 1 $USERS | xargs -P 48 -I{} bash -c 'mkuser {}' > $D/tokens.txt
echo "토큰 $(grep -c '^eyJ' $D/tokens.txt)개, 준비 $(( $(date +%s) - $(cat $D/prep-start) ))초" | tee $D/prep.txt
grep '^eyJ' $D/tokens.txt > $D/tokens.ok; mv $D/tokens.ok $D/tokens.txt
# 워밍업: 소수 응모로 경로 데우기(별도 템플릿)
W=$(curl -s -X POST localhost:$CP/api/v1/coupon-templates -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' \
  -d '{"name":"warm","discountType":"FIXED","discountValue":1000,"minOrderAmount":0,"maxIssueCount":1000000,"validDays":30,"firstCome":true}' | sed -E 's/.*"templateId":([0-9]+).*/\1/')
head -400 $D/tokens.txt | while read t; do curl -s -o /dev/null -X POST localhost:$CP/api/v1/coupon-templates/$W/entries -H "Authorization: Bearer $t"; done
sleep 8
uptime > $D/load-start.txt
# 1초 기록: 응모 상태별 수 + 쿠폰 지표(소비자 지연·건당 시간·풀)
( while true; do
    now=$(python3 -c 'import time; print(f"{time.time():.3f}")')
    st=$(q -e "SELECT status, COUNT(*) FROM coupon_db.first_come_issue_results WHERE template_id = $TEMPLATE GROUP BY status" | tr '\t\n' ': ' )
    m=$(curl -s -m 2 localhost:$CM/actuator/prometheus | grep -E '^(spring_kafka_listener_seconds_(count|sum)\{[^}]*coupon-issuer|kafka_consumer_fetch_manager_records_lag\{[^}]*coupon-issue-requests|hikaricp_connections_(active|pending)|process_cpu_usage)' | sed -E 's/\{[^}]*(topic="[^"]*")?[^}]*\}/ /' | tr '\n' ' ')
    echo "$now | $st | $m"
    sleep 1
  done >> $D/monitor.txt ) &
echo $! > $RUN/sampler.pid
date +%s > $D/main-start
k6 run -q -e TOKENS=$D/tokens.txt -e TEMPLATE=$TEMPLATE -e RATE=$RATE -e DUR=$DUR --summary-export $D/k6.json $HERE/first-come-coupon.js > $D/k6.txt 2>&1
date +%s > $D/main-end
# 최종 결과 건수가 202 건수에 도달할 때까지 최대 180초 기다림
accepted=$(python3 -c 'import json, sys; print(json.load(open(sys.argv[1]))["metrics"].get("accepted", {}).get("count", 0))' "$D/k6.json")
for i in $(seq 1 180); do
  decided=$(q -e "SELECT COUNT(*) FROM coupon_db.first_come_issue_results WHERE template_id = $TEMPLATE")
  [ "$decided" -ge "$accepted" ] && break
  sleep 1
done
sleep 3
kill $(cat $RUN/sampler.pid) 2>/dev/null
q -e "SELECT status, COUNT(*), MIN(decided_at), MAX(decided_at) FROM coupon_db.first_come_issue_results WHERE template_id = $TEMPLATE GROUP BY status" > $D/entries-status.txt
q -e "SELECT FLOOR(UNIX_TIMESTAMP(decided_at)) s, COUNT(*) FROM coupon_db.first_come_issue_results WHERE template_id = $TEMPLATE AND status = 'ISSUED' GROUP BY s ORDER BY s" > $D/issued-per-second.txt
q -e "SELECT s.issued_count, t.max_issue_count
      FROM coupon_db.coupon_templates t
      JOIN coupon_db.coupon_issuance_counters s ON s.template_id = t.id
      WHERE t.id = $TEMPLATE" > "$D/template-count.txt" || exit 1
if [ ! -s "$D/template-count.txt" ]; then
  echo "쿠폰 템플릿 $TEMPLATE 의 발급 집계를 찾을 수 없습니다." >&2
  exit 1
fi
python3 $HERE/first-come-coupon-summary.py $D > $D/summary.txt
cat $D/summary.txt $D/k6.txt | head -60
