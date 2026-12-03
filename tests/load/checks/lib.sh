#!/usr/bin/env bash
# checks/ 전체 공용(옛 E1~E6, 가벼운 확인). 새 MySQL·Kafka·Valkey(Redis 호환) 컨테이너와 앱 네 개를 띄우고 내립니다.
# 고정 포트의 Docker 컨테이너를 쓰므로 한 번에 하나씩 실행합니다(다른 시험과 동시에 돌리지 않음).
# 앱 jar는 main 작업 트리와 떼어 둔 worktree(SRC)에서 빌드한 것을 씁니다(다른 세션의 수정과 섞이지 않게).
# 준비: git worktree add --detach $SRC <커밋> && (cd $SRC && JAVA_HOME=<JDK 25> ./gradlew bootJar)  (2026-11-28 측정은 ae897d2)
# 사용 예(판마다 새 인프라): ./flow-rounds.sh rate200 200 0 / ./hot-product-lock.sh / ./first-come-coupon.sh / ./old-claim-query.sh / ./reconcile-unknown.sh
SRC=${SRC:-${TMPDIR:-/tmp}/commerce-load-checks-src}
APPS=$SRC; [ -d "$SRC/services" ] && APPS=$SRC/services # 옛 커밋은 루트, 새 구조는 services/ 아래
RUNNER=boot; [ -d "$APPS/user/app" ] && RUNNER=app # 모듈 분리 전 커밋은 실행 모듈이 app
HERE=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
. "$HERE/../providers.sh"
. "$HERE/../../images.properties" # 컨테이너 이미지 단일 출처(MYSQL_IMAGE 등)
FLOW=$HERE/../checkout/flow.js
OUT=${OUT:-$HERE/../out/checks} # 원자료. tests/load/out은 git 제외
RUN=${RUN:-/tmp/load-checks-run} # 로그·pid(저장소 밖)
JDK=${JDK:-$(/usr/libexec/java_home -v 25)}
URL="jdbc:mysql://localhost:3307/%s?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"
OP=18080; CP=18081; NP=18082; UP=18083; OM=9080; CM=9081; NM=9082; UM=9083
COMMON="--spring.profiles.active=local --server.address=127.0.0.1"
JWKS="--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:$UP/.well-known/jwks.json"
ADMIN_EMAIL=admin@load.test; PASSWORD=load-test-1234
K6ENV="-e ORDER=http://localhost:$OP -e COUPON=http://localhost:$CP -e USER=http://localhost:$UP -e ADMIN_EMAIL=$ADMIN_EMAIL"
mkdir -p "$OUT" "$RUN"

q() { docker exec load-checks-mysql mysql -uroot -proot -N "$@" 2>/dev/null; }

infra_up() { # 인자: MySQL 추가 옵션
  docker rm -f load-checks-mysql load-checks-kafka load-checks-redis >/dev/null 2>&1; sleep 2
  docker run -d --name load-checks-mysql -e MYSQL_ROOT_PASSWORD=root -e MYSQL_DATABASE=order_db -p 127.0.0.1:3307:3306 $MYSQL_IMAGE --max-connections=500 "$@" >/dev/null
  docker run -d --name load-checks-kafka -p 127.0.0.1:9092:9092 $KAFKA_IMAGE >/dev/null
  docker run -d --name load-checks-redis -p 127.0.0.1:6379:6379 $VALKEY_IMAGE >/dev/null
  until q -e "CREATE DATABASE IF NOT EXISTS coupon_db; CREATE DATABASE IF NOT EXISTS notification_db; CREATE DATABASE IF NOT EXISTS user_db" >/dev/null; do sleep 2; done
  sleep 8 # Kafka 기동
}

order_up() { # 인자: 추가 실행 인수. ORDER_XMX로 힙 조정 가능
  $JDK/bin/java -Xms512m -Xmx512m -jar $APPS/order/$RUNNER/build/libs/order-service.jar $COMMON $JWKS \
    --spring.datasource.url="$(printf "$URL" order_db)" --server.port=$OP --management.server.port=$OM --commerce.coupon-base-url=http://localhost:$CP \
    --commerce.fake-pg-latency=${PG_LATENCY:-300ms} --commerce.relay-workers=${RELAY_WORKERS:-1} "$@" > $RUN/order.log 2>&1 &
  echo $! > $RUN/order.pid
}

apps_up() { # 인자: order 추가 실행 인수
  providers_up "$SRC" "$RUN" "${PG_LATENCY:-300ms}" || return 1
  $JDK/bin/java -Xms256m -Xmx256m -jar $APPS/user/$RUNNER/build/libs/user-service.jar $COMMON \
    --spring.datasource.url="$(printf "$URL" user_db)" --server.port=$UP --management.server.port=$UM > $RUN/user.log 2>&1 &
  echo $! > $RUN/user.pid
  until curl -sf -o /dev/null localhost:$UP/.well-known/jwks.json; do sleep 1; done
  $JDK/bin/java -Xms512m -Xmx512m -jar $APPS/coupon/$RUNNER/build/libs/coupon-service.jar $COMMON $JWKS \
    --spring.datasource.url="$(printf "$URL" coupon_db)" --server.port=$CP --management.server.port=$CM $COUPON_EXTRA > $RUN/coupon.log 2>&1 &
  echo $! > $RUN/coupon.pid
  order_up "$@"
  $JDK/bin/java -Xms256m -Xmx256m -jar $APPS/notification/$RUNNER/build/libs/notification-service.jar $COMMON $JWKS \
    --spring.datasource.url="$(printf "$URL" notification_db)" --server.port=$NP --management.server.port=$NM > $RUN/notification.log 2>&1 &
  echo $! > $RUN/notification.pid
  until { kill -0 $(cat $RUN/order.pid) 2>/dev/null || { echo "order 기동 실패:"; grep -m3 -E 'Caused by.*(Exception|Error)' $RUN/order.log | tail -2; return 1; }; } \
     && [ "$(curl -s -o /dev/null -w '%{http_code}' localhost:$OP/api/v1/cart)" = 401 ] \
     && [ "$(curl -s -o /dev/null -w '%{http_code}' localhost:$CP/api/v1/users/me/coupons)" = 401 ] \
     && [ "$(curl -s -o /dev/null -w '%{http_code}' localhost:$NP/api/v1/users/me/notifications)" = 401 ]; do sleep 1; done
  curl -s -o /dev/null -X POST localhost:$UP/api/v1/users -H 'Content-Type: application/json' \
    -d "{\"email\":\"$ADMIN_EMAIL\",\"password\":\"$PASSWORD\",\"name\":\"admin\"}"
  q -e "UPDATE user_db.users SET role = 'ADMIN' WHERE email = '$ADMIN_EMAIL'"
}

stop_app() { kill -9 $(cat $RUN/$1.pid) 2>/dev/null; true; }
all_down() {
  providers_down "$RUN"
  for a in order coupon notification user; do stop_app $a; done
  kill $(cat $RUN/sampler.pid) 2>/dev/null
  docker rm -f load-checks-mysql load-checks-kafka load-checks-redis >/dev/null 2>&1
}

sampler() { # 인자: 관리 포트, 출력 파일. 1초마다 필요한 지표만 epoch와 함께 덧붙임
  ( exec bash -c '
    while true; do
      t=$(date +%s)
      curl -s -m 2 localhost:'"$1"'/actuator/prometheus | grep -E "^(hikaricp_connections_(active|idle|pending|max|usage_seconds_(count|sum)|acquire_seconds_(count|sum))|tomcat_threads_(busy|current)_threads|process_cpu_usage|system_cpu_usage|http_server_requests_seconds_count\{.*confirm)" | sed "s/^/$t /"
      sleep 1
    done >> '"$2"'' ) &
  echo $! > $RUN/sampler.pid
}
