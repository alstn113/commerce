#!/usr/bin/env bash
# 사용: tests/load/checkout/run.sh up            # MySQL·Kafka·Valkey + 앱 네 개(local 프로필) 기동, 관리자 계정 준비
#       tests/load/checkout/run.sh smoke         # 정상 결제 1회. 실패하면 측정하지 않음
#       tests/load/checkout/run.sh k6 RATE [HOT]  # 결제 1회 확인 → 30초 측정 + 정합성 조회
#       tests/load/checkout/run.sh down
set -euo pipefail
cd "$(dirname "$0")/../../.."
. tests/load/providers.sh
. tests/images.properties # 컨테이너 이미지 단일 출처(MYSQL_IMAGE 등)
OUT=tests/load/out; mkdir -p $OUT
JDK=${JDK:-$(/usr/libexec/java_home -v 25)} # 빌드 대상이 JDK 25
URL="jdbc:mysql://localhost:3307/%s?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"
LATENCY=${PG_LATENCY:-300ms} # 가짜 토스 승인 지연(가정 값)
# 다른 실습이 8080대를 쓰는 일이 있어 측정용 포트를 따로 둡니다.
OP=18080; CP=18081; NP=18082; UP=18083
# 관리 포트(Prometheus가 긁는 /actuator/prometheus)는 infra/monitoring/prometheus/prometheus.yml의 대상 포트와 맞춥니다. 루프백에만 열립니다.
OM=9080; CM=9081; NM=9082; UM=9083
JWKS="--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:$UP/.well-known/jwks.json"
# local 프로필: /dev 엔드포인트, JWT 서명 키 자동 생성, 로컬 내부 서비스 토큰. 루프백에만 바인딩합니다.
COMMON="--spring.profiles.active=local --server.address=127.0.0.1"
ADMIN_EMAIL=admin@load.test; PASSWORD=load-test-1234
K6ENV="-e ORDER=http://localhost:$OP -e COUPON=http://localhost:$CP -e USER=http://localhost:$UP -e ADMIN_EMAIL=$ADMIN_EMAIL"

smoke() {
  k6 run -q $K6ENV -e SMOKE=1 -e SALT=$RANDOM -e TEMPLATES=1 tests/load/checkout/flow.js > $OUT/smoke.txt 2>&1 \
    || { echo "결제 1회 확인 실패: $OUT/smoke.txt"; exit 1; }
  echo smoke ok
}

case "$1" in
up)
  docker inspect commerce-k6-mysql >/dev/null 2>&1 || docker run -d --name commerce-k6-mysql -e MYSQL_ROOT_PASSWORD=root -e MYSQL_DATABASE=order_db -p 127.0.0.1:3307:3306 \
    $MYSQL_IMAGE --max-connections=500 >/dev/null
  # 첫 기동 때 MySQL은 초기화 후 한 번 재시작합니다. 그 사이에 걸리지 않게 DB 생성이 성공할 때까지 다시 시도합니다.
  until docker exec commerce-k6-mysql mysql -uroot -proot -e "CREATE DATABASE IF NOT EXISTS coupon_db; CREATE DATABASE IF NOT EXISTS notification_db; CREATE DATABASE IF NOT EXISTS user_db" >/dev/null 2>&1; do sleep 2; done
  docker inspect commerce-k6-kafka >/dev/null 2>&1 || docker run -d --name commerce-k6-kafka -p 127.0.0.1:9092:9092 $KAFKA_IMAGE >/dev/null
  docker inspect commerce-k6-redis >/dev/null 2>&1 || docker run -d --name commerce-k6-redis -p 127.0.0.1:6379:6379 "$VALKEY_IMAGE" >/dev/null
  JAVA_HOME=$JDK ./gradlew -q bootJar
  providers_up "$PWD" "$OUT" "$LATENCY"
  $JDK/bin/java -Xms256m -Xmx256m -jar services/user/boot/build/libs/user-service.jar $COMMON \
    --spring.datasource.url="$(printf "$URL" user_db)" --server.port=$UP --management.server.port=$UM > $OUT/user.log 2>&1 &
  echo $! > $OUT/user.pid
  until curl -sf -o /dev/null localhost:$UP/.well-known/jwks.json; do sleep 1; done
  $JDK/bin/java -Xms512m -Xmx512m -jar services/coupon/boot/build/libs/coupon-service.jar $COMMON $JWKS \
    --spring.datasource.url="$(printf "$URL" coupon_db)" --server.port=$CP --management.server.port=$CM > $OUT/coupon.log 2>&1 &
  echo $! > $OUT/coupon.pid
  $JDK/bin/java -Xms512m -Xmx512m -jar services/order/boot/build/libs/order-service.jar $COMMON $JWKS \
    --spring.datasource.url="$(printf "$URL" order_db)" --server.port=$OP --management.server.port=$OM --commerce.coupon-base-url=http://localhost:$CP \
    --commerce.relay-workers=${RELAY_WORKERS:-1} > $OUT/order.log 2>&1 &
  echo $! > $OUT/order.pid
  $JDK/bin/java -Xms256m -Xmx256m -jar services/notification/boot/build/libs/notification-service.jar $COMMON $JWKS \
    --spring.datasource.url="$(printf "$URL" notification_db)" --server.port=$NP --management.server.port=$NM > $OUT/notification.log 2>&1 &
  echo $! > $OUT/notification.pid
  # 보안 설정까지 올라왔는지 보려고 토큰 없는 요청이 401인지 확인합니다.
  until [ "$(curl -s -o /dev/null -w '%{http_code}' localhost:$OP/api/v1/cart)" = 401 ] \
     && [ "$(curl -s -o /dev/null -w '%{http_code}' localhost:$CP/api/v1/users/me/coupons)" = 401 ] \
     && [ "$(curl -s -o /dev/null -w '%{http_code}' localhost:$NP/api/v1/users/me/notifications)" = 401 ]; do sleep 1; done
  # 관리자는 API 없이 DB에서 만듭니다(이미 있으면 409).
  curl -s -o /dev/null -X POST localhost:$UP/api/v1/users -H 'Content-Type: application/json' \
    -d "{\"email\":\"$ADMIN_EMAIL\",\"password\":\"$PASSWORD\",\"name\":\"admin\"}"
  docker exec commerce-k6-mysql mysql -uroot -proot -e "UPDATE user_db.users SET role = 'ADMIN' WHERE email = '$ADMIN_EMAIL'" 2>/dev/null
  echo up ;;
smoke)
  smoke ;;
k6)
  RATE=$2; HOT=${3:-0}; TAG="rate${RATE}-hot${HOT}"
  smoke
  uptime > $OUT/$TAG-load.txt # 측정 시작 시점의 기계 부하(다른 작업과 CPU를 나눠 썼는지 확인용)
  k6 run -q $K6ENV -e RATE=$RATE -e HOT=$HOT -e SALT=$RANDOM --summary-export $OUT/$TAG.json tests/load/checkout/flow.js > $OUT/$TAG.txt 2>&1 || true
  sleep 5 # 릴레이가 outbox를 비울 시간
  curl -s localhost:$OP/dev/consistency > $OUT/$TAG-consistency.json
  docker exec commerce-k6-mysql mysql -uroot -proot -N coupon_db -e "
    SELECT 'coupon_status', status, COUNT(*) FROM user_coupons GROUP BY status;
    SELECT 'usage_status', status, COUNT(*) FROM coupon_usages GROUP BY status;" > $OUT/$TAG-coupon.txt
  docker exec commerce-k6-mysql mysql -uroot -proot -N -e "
    SELECT 'event_status', status, COUNT(*) FROM order_db.order_outbox_events GROUP BY status;
    SELECT 'inbox', event_type, COUNT(*) FROM notification_db.inbox GROUP BY event_type;
    SELECT 'notification', status, COUNT(*) FROM notification_db.notifications GROUP BY status;
    SELECT 'pending_notifications', 0, COUNT(*) FROM notification_db.notifications WHERE status = 'PENDING';" > $OUT/$TAG-events.txt 2>/dev/null || true
  # 사건 발생 → 발송 지연(ms) 분포
  docker exec commerce-k6-mysql mysql -uroot -proot -N -e "SELECT TIMESTAMPDIFF(MICROSECOND, e.occurred_at, n.provider_accepted_at) DIV 1000
    FROM notification_db.notifications n JOIN notification_db.inbox e USING(event_id) WHERE n.provider_accepted_at IS NOT NULL" 2>/dev/null \
    | sort -n | awk '{a[NR]=$1} END {if (NR) printf "notify_lag_ms p50=%d p99=%d max=%d n=%d\n", a[int(NR*0.5)+1], a[int(NR*0.99)], a[NR], NR}' >> $OUT/$TAG-events.txt
  echo $TAG done ;;
restart) # DB는 그대로 두고 앱만 다시 띄움(밀린 outbox로 릴레이 처리량을 재기 위해)
  kill $(cat $OUT/order.pid) $(cat $OUT/coupon.pid) $(cat $OUT/notification.pid) $(cat $OUT/user.pid) 2>/dev/null || true; sleep 3
  "$0" up ;;
down)
  kill $(cat $OUT/order.pid) $(cat $OUT/coupon.pid) $(cat $OUT/notification.pid) $(cat $OUT/user.pid) 2>/dev/null || true
  providers_down "$OUT"
  docker rm -f commerce-k6-mysql commerce-k6-kafka commerce-k6-redis >/dev/null; echo down ;;
esac
