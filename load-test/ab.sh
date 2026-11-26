#!/usr/bin/env bash
# 전환 전(A)·뒤(B) jar를 번갈아 초당 200회 30초. 판마다 DB를 새로 만들어 쌓인 행의 영향을 없앱니다.
S=${AB_DIR:-/tmp/commerce-ab} # 전환 전 코드 worktree와 결과를 둘 곳
C=~/Desktop/힘내자/commerce; OUT=$S/ab-out; mkdir -p $OUT
JDK=$HOME/Library/Java/JavaVirtualMachines/corretto-17.0.14/Contents/Home
URL="jdbc:mysql://localhost:3307/%s?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"
A=$S/ab-before; B=$C # A 준비: git worktree add $S/ab-before 3e194c0 && (cd $S/ab-before && ./gradlew bootJar)
docker inspect commerce-k6-mysql >/dev/null 2>&1 || docker run -d --name commerce-k6-mysql -e MYSQL_ROOT_PASSWORD=root -e MYSQL_DATABASE=order_db -p 3307:3306 mysql:8.4 --max-connections=500 >/dev/null
docker inspect commerce-k6-kafka >/dev/null 2>&1 || docker run -d --name commerce-k6-kafka -p 9092:9092 apache/kafka:4.1.1 >/dev/null
until docker exec commerce-k6-mysql mysql -uroot -proot -e "SELECT 1" >/dev/null 2>&1; do sleep 2; done; sleep 5
for round in A1 B1 A2 B2; do
  v=${round:0:1}
  if [ $v = A ]; then oj=$A/order-service/build/libs/order-service.jar; cj=$A/coupon-service/build/libs/coupon-service.jar; nj=$A/notification-service/build/libs/notification-service.jar
  else oj=$B/order/app/build/libs/order-service.jar; cj=$B/coupon/app/build/libs/coupon-service.jar; nj=$B/notification/app/build/libs/notification-service.jar; fi
  until docker exec commerce-k6-mysql mysql -uroot -proot -e "DROP DATABASE IF EXISTS order_db; DROP DATABASE IF EXISTS coupon_db; DROP DATABASE IF EXISTS notification_db; CREATE DATABASE order_db; CREATE DATABASE coupon_db; CREATE DATABASE notification_db" >/dev/null 2>&1; do sleep 2; done
  $JDK/bin/java -Xms512m -Xmx512m -jar $cj --spring.datasource.url="$(printf "$URL" coupon_db)" --server.port=18081 > $OUT/$round-coupon.log 2>&1 & cp=$!
  $JDK/bin/java -Xms512m -Xmx512m -jar $oj --spring.datasource.url="$(printf "$URL" order_db)" --server.port=18080 --commerce.coupon-base-url=http://localhost:18081 \
    --commerce.dev-endpoints=true --commerce.fake-pg-latency=300ms --commerce.relay-workers=4 > $OUT/$round-order.log 2>&1 & op=$!
  $JDK/bin/java -Xms256m -Xmx256m -jar $nj --spring.datasource.url="$(printf "$URL" notification_db)" --server.port=18082 > $OUT/$round-notification.log 2>&1 & np=$!
  until curl -sf -o /dev/null -X POST localhost:18080/webhooks/toss -H 'Content-Type: application/json' -d '{}' && curl -s -o /dev/null localhost:18081/users/0/coupons; do sleep 1; done
  sleep 3
  echo "$round $(uptime)" > $OUT/$round-load.txt
  k6 run -q -e ORDER=http://localhost:18080 -e COUPON=http://localhost:18081 -e RATE=200 -e SALT=$RANDOM $C/load-test/flow.js > $OUT/$round.txt 2>&1
  sleep 8
  curl -s localhost:18080/dev/consistency > $OUT/$round-consistency.json
  docker exec commerce-k6-mysql mysql -uroot -proot -N -e "SELECT status, COUNT(*) FROM order_db.order_events GROUP BY status;
    SELECT 'notify', status, COUNT(*) FROM notification_db.notifications GROUP BY status" > $OUT/$round-events.txt 2>/dev/null
  kill $op $cp $np; wait $op $cp $np 2>/dev/null; sleep 3
done
docker rm -f commerce-k6-mysql commerce-k6-kafka >/dev/null
for r in A1 B1 A2 B2; do echo "== $r"; cat $OUT/$r-load.txt | sed 's/.*load averages/load/'; grep -E "paid\.|step_order|step_prepare|step_confirm|dropped" $OUT/$r.txt; cat $OUT/$r-consistency.json; echo; cat $OUT/$r-events.txt | tr '\n' ' '; echo; done
