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

case "$1" in
up)
  docker inspect commerce-k6-mysql >/dev/null 2>&1 || docker run -d --name commerce-k6-mysql -e MYSQL_ROOT_PASSWORD=root -e MYSQL_DATABASE=order_db -p 3307:3306 \
    mysql:8.4 --max-connections=500 >/dev/null
  until docker exec commerce-k6-mysql mysql -uroot -proot -e "SELECT 1" >/dev/null 2>&1; do sleep 1; done
  docker exec commerce-k6-mysql mysql -uroot -proot -e "CREATE DATABASE IF NOT EXISTS coupon_db; CREATE DATABASE IF NOT EXISTS notification_db"
  docker inspect commerce-k6-kafka >/dev/null 2>&1 || docker run -d --name commerce-k6-kafka -p 9092:9092 apache/kafka:4.1.1 >/dev/null
  JAVA_HOME=$JDK ./gradlew -q bootJar
  $JDK/bin/java -Xms512m -Xmx512m -jar coupon-service/build/libs/coupon-service.jar \
    --spring.datasource.url="$(printf "$URL" coupon_db)" > $OUT/coupon.log 2>&1 &
  echo $! > $OUT/coupon.pid
  $JDK/bin/java -Xms512m -Xmx512m -jar order-service/build/libs/order-service.jar \
    --spring.datasource.url="$(printf "$URL" order_db)" --commerce.dev-endpoints=true \
    --commerce.fake-pg-latency=$LATENCY --commerce.relay-workers=${RELAY_WORKERS:-1} > $OUT/order.log 2>&1 &
  echo $! > $OUT/order.pid
  $JDK/bin/java -Xms256m -Xmx256m -jar notification-service/build/libs/notification-service.jar \
    --spring.datasource.url="$(printf "$URL" notification_db)" > $OUT/notification.log 2>&1 &
  echo $! > $OUT/notification.pid
  until curl -sf -o /dev/null -X POST localhost:8080/webhooks/toss -H 'Content-Type: application/json' -d '{}' \
     && curl -s -o /dev/null localhost:8081/users/0/coupons; do sleep 1; done
  echo up ;;
k6)
  RATE=$2; HOT=${3:-0}; TAG="rate${RATE}-hot${HOT}"
  k6 run -q -e RATE=$RATE -e HOT=$HOT -e SALT=$RANDOM --summary-export $OUT/$TAG.json load-test/flow.js > $OUT/$TAG.txt 2>&1 || true
  sleep 5 # 릴레이가 outbox를 비울 시간
  curl -s localhost:8080/dev/consistency > $OUT/$TAG-consistency.json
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
