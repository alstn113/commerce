#!/usr/bin/env bash
# 전환 전(A)·뒤(B) jar를 번갈아 초당 200회 30초. 판마다 DB를 새로 만들어 쌓인 행의 영향을 없앱니다.
# 판마다 그 버전의 flow.js와 기동 방법을 씁니다(A가 JWT 이전 코드면 A의 flow.js가 X-User-Id를 씀).
# B는 user 서비스까지 띄우고, 관리자 계정을 DB에서 만든 뒤 정상 결제 1회(SMOKE)가 통과해야 측정합니다.
S=${AB_DIR:-/tmp/commerce-ab} # 전환 전 코드 worktree와 결과를 둘 곳
C=$(cd "$(dirname "$0")/../../.." && pwd); OUT=$S/ab-out; mkdir -p $OUT
. "$C/tests/load/providers.sh"
. "$C/tests/images.properties" # 컨테이너 이미지 단일 출처(MYSQL_IMAGE 등)
JDK_A=${JDK_A:-$HOME/Library/Java/JavaVirtualMachines/corretto-17.0.14/Contents/Home} # A를 빌드한 JDK
JDK_B=${JDK_B:-$(/usr/libexec/java_home -v 25)}
URL="jdbc:mysql://localhost:3307/%s?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"
A=$S/ab-before; B=$C # A 준비: git worktree add $S/ab-before 3ea704d && (cd $S/ab-before && ./gradlew bootJar)
ADMIN_EMAIL=admin@load.test; PASSWORD=load-test-1234
docker inspect commerce-k6-mysql >/dev/null 2>&1 || docker run -d --name commerce-k6-mysql -e MYSQL_ROOT_PASSWORD=root -e MYSQL_DATABASE=order_db -p 127.0.0.1:3307:3306 $MYSQL_IMAGE --max-connections=500 >/dev/null
docker inspect commerce-k6-kafka >/dev/null 2>&1 || docker run -d --name commerce-k6-kafka -p 127.0.0.1:9092:9092 $KAFKA_IMAGE >/dev/null
docker inspect commerce-k6-redis >/dev/null 2>&1 || docker run -d --name commerce-k6-redis -p 127.0.0.1:6379:6379 "$VALKEY_IMAGE" >/dev/null
until docker exec commerce-k6-mysql mysql -uroot -proot -e "SELECT 1" >/dev/null 2>&1; do sleep 2; done; sleep 5
for round in A1 B1 A2 B2; do
  v=${round:0:1}
  until docker exec commerce-k6-mysql mysql -uroot -proot -e "DROP DATABASE IF EXISTS order_db; DROP DATABASE IF EXISTS coupon_db; DROP DATABASE IF EXISTS notification_db; DROP DATABASE IF EXISTS user_db; CREATE DATABASE order_db; CREATE DATABASE coupon_db; CREATE DATABASE notification_db; CREATE DATABASE user_db" >/dev/null 2>&1; do sleep 2; done
  up=""
  if [ $v = A ]; then
    JDK=$JDK_A; FLOW=$A/load-test/flow.js
    oj=$A/order-service/build/libs/order-service.jar; cj=$A/coupon-service/build/libs/coupon-service.jar; nj=$A/notification-service/build/libs/notification-service.jar
    COMMON="--server.address=127.0.0.1"; DEV="--commerce.dev-endpoints=true"; JWKS=""; K6ENV=""
  else
    providers_up "$B" "$OUT" || exit 1
    trap 'providers_down "$OUT"' EXIT
    JDK=$JDK_B; FLOW=$B/tests/load/checkout/flow.js
    oj=$B/services/order/boot/build/libs/order-service.jar; cj=$B/services/coupon/boot/build/libs/coupon-service.jar; nj=$B/services/notification/boot/build/libs/notification-service.jar
    COMMON="--spring.profiles.active=local --server.address=127.0.0.1"; DEV=""
    JWKS="--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:18083/.well-known/jwks.json"
    K6ENV="-e USER=http://localhost:18083 -e ADMIN_EMAIL=$ADMIN_EMAIL"
    $JDK/bin/java -Xms256m -Xmx256m -jar $B/services/user/boot/build/libs/user-service.jar $COMMON --spring.datasource.url="$(printf "$URL" user_db)" --server.port=18083 > $OUT/$round-user.log 2>&1 & up=$!
    until curl -sf -o /dev/null localhost:18083/.well-known/jwks.json; do sleep 1; done
    curl -s -o /dev/null -X POST localhost:18083/api/v1/users -H 'Content-Type: application/json' -d "{\"email\":\"$ADMIN_EMAIL\",\"password\":\"$PASSWORD\",\"name\":\"admin\"}"
    docker exec commerce-k6-mysql mysql -uroot -proot -e "UPDATE user_db.users SET role = 'ADMIN' WHERE email = '$ADMIN_EMAIL'" 2>/dev/null
  fi
  $JDK/bin/java -Xms512m -Xmx512m -jar $cj $COMMON $JWKS --spring.datasource.url="$(printf "$URL" coupon_db)" --server.port=18081 > $OUT/$round-coupon.log 2>&1 & cp=$!
  $JDK/bin/java -Xms512m -Xmx512m -jar $oj $COMMON $JWKS $DEV --spring.datasource.url="$(printf "$URL" order_db)" --server.port=18080 --commerce.coupon-base-url=http://localhost:18081 \
    --commerce.fake-pg-latency=300ms --commerce.relay-workers=4 > $OUT/$round-order.log 2>&1 & op=$!
  $JDK/bin/java -Xms256m -Xmx256m -jar $nj $COMMON $JWKS --spring.datasource.url="$(printf "$URL" notification_db)" --server.port=18082 > $OUT/$round-notification.log 2>&1 & np=$!
  until curl -sf -o /dev/null -X POST localhost:18080/api/v1/webhooks/toss -H 'Content-Type: application/json' -d '{}' \
     && [ "$(curl -s -o /dev/null -w '%{http_code}' localhost:18081/actuator/health)" != 000 ]; do sleep 1; done
  sleep 3
  if [ $v = B ] && ! k6 run -q -e ORDER=http://localhost:18080 -e COUPON=http://localhost:18081 $K6ENV -e SMOKE=1 -e TEMPLATES=1 -e SALT=$RANDOM $FLOW > $OUT/$round-smoke.txt 2>&1; then
    echo "$round 결제 1회 확인 실패, 측정 중단: $OUT/$round-smoke.txt"; kill $op $cp $np $up; exit 1
  fi
  echo "$round $(uptime)" > $OUT/$round-load.txt
  k6 run -q -e ORDER=http://localhost:18080 -e COUPON=http://localhost:18081 $K6ENV -e RATE=200 -e SALT=$RANDOM $FLOW > $OUT/$round.txt 2>&1
  sleep 8
  curl -s localhost:18080/dev/consistency > $OUT/$round-consistency.json
  docker exec commerce-k6-mysql mysql -uroot -proot -N -e "SELECT status, COUNT(*) FROM order_db.order_outbox_events GROUP BY status;
    SELECT 'notify', status, COUNT(*) FROM notification_db.notifications GROUP BY status" > $OUT/$round-events.txt 2>/dev/null
  providers_down "$OUT"
  kill $op $cp $np $up; wait $op $cp $np $up 2>/dev/null; sleep 3
done
docker rm -f commerce-k6-mysql commerce-k6-kafka >/dev/null
for r in A1 B1 A2 B2; do echo "== $r"; cat $OUT/$r-load.txt | sed 's/.*load averages/load/'; grep -E "paid\.|step_checkout|step_order|step_prepare|step_confirm|dropped" $OUT/$r.txt; cat $OUT/$r-consistency.json; echo; cat $OUT/$r-events.txt | tr '\n' ' '; echo; done
