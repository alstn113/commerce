#!/usr/bin/env bash
# 사용: load-test/run.sh up            # MySQL + 두 앱 기동
#       load-test/run.sh k6 RATE [HOT]  # 30초 측정 + 정합성 조회
#       load-test/run.sh down
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=load-test/out; mkdir -p $OUT
JDK=$HOME/Library/Java/JavaVirtualMachines/corretto-17.0.14/Contents/Home
URL="jdbc:mysql://localhost:3307/%s?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"
LATENCY=${PG_LATENCY:-300ms} # 가짜 토스 승인 지연(가정 값)
# 다른 실습이 8080대를 쓰는 일이 있어 측정용 포트를 따로 둡니다.
OP=18080; CP=18081; NP=18082

case "$1" in
up)
  docker inspect commerce-k6-mysql >/dev/null 2>&1 || docker run -d --name commerce-k6-mysql -e MYSQL_ROOT_PASSWORD=root -e MYSQL_DATABASE=order_db -p 3307:3306 \
    mysql:8.4 --max-connections=500 >/dev/null
  # 첫 기동 때 MySQL은 초기화 후 한 번 재시작합니다. 그 사이에 걸리지 않게 DB 생성이 성공할 때까지 다시 시도합니다.
  until docker exec commerce-k6-mysql mysql -uroot -proot -e "CREATE DATABASE IF NOT EXISTS coupon_db; CREATE DATABASE IF NOT EXISTS notification_db" >/dev/null 2>&1; do sleep 2; done
  docker inspect commerce-k6-kafka >/dev/null 2>&1 || docker run -d --name commerce-k6-kafka -p 9092:9092 apache/kafka:4.1.1 >/dev/null
  JAVA_HOME=$JDK ./gradlew -q bootJar
  $JDK/bin/java -Xms512m -Xmx512m -jar coupon/app/build/libs/coupon-service.jar \
    --spring.datasource.url="$(printf "$URL" coupon_db)" --server.port=$CP > $OUT/coupon.log 2>&1 &
  echo $! > $OUT/coupon.pid
  $JDK/bin/java -Xms512m -Xmx512m -jar order/app/build/libs/order-service.jar \
    --spring.datasource.url="$(printf "$URL" order_db)" --server.port=$OP --commerce.coupon-base-url=http://localhost:$CP --commerce.dev-endpoints=true \
    --commerce.fake-pg-latency=$LATENCY --commerce.relay-workers=${RELAY_WORKERS:-1} > $OUT/order.log 2>&1 &
  echo $! > $OUT/order.pid
  $JDK/bin/java -Xms256m -Xmx256m -jar notification/app/build/libs/notification-service.jar \
    --spring.datasource.url="$(printf "$URL" notification_db)" --server.port=$NP > $OUT/notification.log 2>&1 &
  echo $! > $OUT/notification.pid
  until curl -sf -o /dev/null -X POST localhost:$OP/webhooks/toss -H 'Content-Type: application/json' -d '{}' \
     && curl -s -o /dev/null localhost:$CP/users/0/coupons; do sleep 1; done
  echo up ;;
k6)
  RATE=$2; HOT=${3:-0}; TAG="rate${RATE}-hot${HOT}"
  uptime > $OUT/$TAG-load.txt # 측정 시작 시점의 기계 부하(다른 작업과 CPU를 나눠 썼는지 확인용)
  k6 run -q -e ORDER=http://localhost:$OP -e COUPON=http://localhost:$CP -e RATE=$RATE -e HOT=$HOT -e SALT=$RANDOM --summary-export $OUT/$TAG.json load-test/flow.js > $OUT/$TAG.txt 2>&1 || true
  sleep 5 # 릴레이가 outbox를 비울 시간
  curl -s localhost:$OP/dev/consistency > $OUT/$TAG-consistency.json
  docker exec commerce-k6-mysql mysql -uroot -proot -N coupon_db -e "
    SELECT 'coupon_status', status, COUNT(*) FROM user_coupons GROUP BY status;
    SELECT 'usage_status', status, COUNT(*) FROM coupon_usages GROUP BY status;" > $OUT/$TAG-coupon.txt
  docker exec commerce-k6-mysql mysql -uroot -proot -N -e "
    SELECT 'event_status', status, COUNT(*) FROM order_db.order_events GROUP BY status;
    SELECT 'inbox', type, COUNT(*) FROM notification_db.inbox GROUP BY type;
    SELECT 'notification', status, COUNT(*) FROM notification_db.notifications GROUP BY status;
    SELECT 'pending_notifications', 0, COUNT(*) FROM notification_db.notifications WHERE status <> 'SENT';" > $OUT/$TAG-events.txt 2>/dev/null || true
  # 사건 발생 → 발송 지연(ms) 분포
  docker exec commerce-k6-mysql mysql -uroot -proot -N -e "SELECT TIMESTAMPDIFF(MICROSECOND, e.occurred_at, n.sent_at) DIV 1000
    FROM notification_db.notifications n JOIN notification_db.inbox e USING(event_id) WHERE n.sent_at IS NOT NULL" 2>/dev/null \
    | sort -n | awk '{a[NR]=$1} END {if (NR) printf "notify_lag_ms p50=%d p99=%d max=%d n=%d\n", a[int(NR*0.5)+1], a[int(NR*0.99)], a[NR], NR}' >> $OUT/$TAG-events.txt
  echo $TAG done ;;
restart) # DB는 그대로 두고 앱만 다시 띄움(밀린 outbox로 릴레이 처리량을 재기 위해)
  kill $(cat $OUT/order.pid) $(cat $OUT/coupon.pid) $(cat $OUT/notification.pid) 2>/dev/null || true; sleep 3
  "$0" up ;;
down)
  kill $(cat $OUT/order.pid) $(cat $OUT/coupon.pid) $(cat $OUT/notification.pid) 2>/dev/null || true
  docker rm -f commerce-k6-mysql commerce-k6-kafka >/dev/null; echo down ;;
esac
