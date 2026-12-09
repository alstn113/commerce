#!/usr/bin/env bash
# 전시(display) 측정 M1~M6(121의 10절). 노트북 한 대 값이라 자릿수와 방향만 봅니다.
# 전제: tests/load/checkout/run.sh up 으로 order(18080)·user(18083)·coupon·notification과 MySQL(3307)·Kafka가 떠 있어야 합니다.
# 사용: tests/load/display/display.sh up                 display 전용 MySQL(3308)·Valkey(16381, Redis 호환)와 display 두 대(8085·8185, 관리 9085·9185)
#       tests/load/display/display.sh seed               상품 200개와 지면 40개(1~20번 30장, 21~40번 200장)
#       tests/load/display/display.sh m1 | m2             단계(≤500/s)·행사(≤5,000/s)
#       tests/load/display/display.sh m3 [empty|filled]   두 대 재시작 뒤 콜드 복구(Redis 비움·채움), 그리고 한 대 롤링
#       tests/load/display/display.sh m4                  편집·철회 반영 지연 각 100회(두 인스턴스 직접 폴링)
#       tests/load/display/display.sh m5 redis|order|db   장애 주입
#       tests/load/display/display.sh m6                  주문 흐름 기준값 3회 + display 5,000/s 추가(catalog 검색·인기는 제외)
#       tests/load/display/display.sh down
set -euo pipefail
cd "$(dirname "$0")/../../.."
. tests/images.properties # 컨테이너 이미지 단일 출처(MYSQL_IMAGE 등)
OUT=tests/load/out; mkdir -p $OUT
JDK=${JDK:-$(/usr/libexec/java_home -v 25)}
OP=18080; UP=18083
DP=(8085 8185); MP=(9085 9185)
DISPLAY_DB_PORT=3308; REDIS_PORT=16381
MYSQL=commerce-k6-mysql; DISPLAY_MYSQL=commerce-k6-display-mysql; REDIS=commerce-k6-display-redis
DISPLAYS="http://localhost:${DP[0]},http://localhost:${DP[1]}"
ADMIN_EMAIL=admin@load.test; PASSWORD=load-test-1234
DB_URL="jdbc:mysql://localhost:$DISPLAY_DB_PORT/display_db?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&connectTimeout=1000&socketTimeout=3000"

start_display() {
  local i=$1
  $JDK/bin/java -Xms256m -Xmx512m -jar services/display/boot/build/libs/display-service.jar \
    --spring.profiles.active=local --server.address=127.0.0.1 --server.port=${DP[$i]} --management.server.port=${MP[$i]} \
    --spring.datasource.url="$DB_URL" --spring.data.redis.port=$REDIS_PORT --display.order.base-url=http://localhost:$OP \
    --spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:$UP/.well-known/jwks.json > $OUT/display$i.log 2>&1 &
  echo $! > $OUT/display$i.pid
}
wait_display() {
  until [ "$(curl -s -o /dev/null -w '%{http_code}' localhost:${DP[$1]}/api/v1/display/exhibitions/1)" != 000 ]; do sleep 0.2; done
}
stop_display() {
  [ -f $OUT/display$1.pid ] && kill "$(cat $OUT/display$1.pid)" 2>/dev/null || true
  while lsof -ti tcp:${DP[$1]} >/dev/null 2>&1; do sleep 0.3; done
}
mysql_display() { docker exec -i $DISPLAY_MYSQL mysql -uroot -proot -N -B --default-character-set=utf8mb4 "$@"; }
now_ms() { python3 -c 'import time;print(int(time.time()*1000))'; }

lookups_total() {
  for port in "${MP[@]}"; do curl -s localhost:$port/actuator/prometheus; done \
    | awk '/^display_order_lookups_total\{/ {s += $2} END {printf "%d\n", s}'
}
cpu_seconds() { ps -o time= -p "$1" | python3 -c 'import sys;p=sys.stdin.read().strip().split(":");print(sum(float(v)*60**i for i,v in enumerate(reversed(p))))'; }

warm_all() {
  for id in $(seq 1 40); do for i in 0 1; do curl -s -o /dev/null localhost:${DP[$i]}/api/v1/display/exhibitions/$id; done; done
  sleep 3
}

# run_k6 LABEL RATE SECONDS PATTERN [k6 -e ...]  → 결과 한 줄을 $OUT/display-results.txt에도 덧붙입니다.
run_k6() {
  local label=$1 rate=$2 seconds=$3 pattern=$4; shift 4
  local l0 l1 c0 c1 started ended elapsed
  uptime | sed 's/.*load averages*: //' > $OUT/$label.load
  l0=$(lookups_total); c0=$(( $(cpu_seconds $(cat $OUT/display0.pid) | cut -d. -f1) + $(cpu_seconds $(cat $OUT/display1.pid) | cut -d. -f1) ))
  started=$(date +%s)
  /usr/bin/time -p -o $OUT/$label.time k6 run -q -e DISPLAYS=$DISPLAYS -e RATE=$rate -e DUR=${seconds}s -e PATTERN=$pattern "$@" \
    --summary-export $OUT/$label.json tests/load/display/display.js > $OUT/$label.txt 2>&1 || true
  ended=$(date +%s); elapsed=$((ended - started))
  l1=$(lookups_total); c1=$(( $(cpu_seconds $(cat $OUT/display0.pid) | cut -d. -f1) + $(cpu_seconds $(cat $OUT/display1.pid) | cut -d. -f1) ))
  local k6cpu; k6cpu=$(awk '/user|sys/ {s += $2} /real/ {r = $2} END {if (r > 0) printf "%.0f", s / r * 100}' $OUT/$label.time)
  local text="cpu(display 합/k6)=$(( (c1 - c0) * 100 / (elapsed > 0 ? elapsed : 1) ))%/${k6cpu}% 시작 부하=$(cat $OUT/$label.load)"
  python3 tests/load/display/display-report.py "$label" $OUT/$label.json $rate $seconds $l0 $l1 "$text" | tee -a $OUT/display-results.txt
}

case "$1" in
up)
  docker inspect $DISPLAY_MYSQL >/dev/null 2>&1 || docker run -d --name $DISPLAY_MYSQL -e MYSQL_ROOT_PASSWORD=root -e MYSQL_DATABASE=display_db \
    -p 127.0.0.1:$DISPLAY_DB_PORT:3306 $MYSQL_IMAGE --max-connections=200 >/dev/null
  until docker exec $DISPLAY_MYSQL mysql -uroot -proot -e "SELECT 1" display_db >/dev/null 2>&1; do sleep 2; done
  # 같은 이름의 컨테이너가 다른 이미지(옛 Redis 등)면 지우고 다시 만듭니다.
  [ "$(docker inspect -f '{{.Config.Image}}' $REDIS 2>/dev/null)" = "$VALKEY_IMAGE" ] || {
    docker rm -f $REDIS >/dev/null 2>&1
    docker run -d --name $REDIS -p 127.0.0.1:$REDIS_PORT:6379 $VALKEY_IMAGE \
      valkey-server --maxmemory 256mb --maxmemory-policy allkeys-lru >/dev/null
  }
  JAVA_HOME=$JDK ./gradlew -q :services:display:boot:bootJar
  for i in 0 1; do start_display $i; done
  for i in 0 1; do wait_display $i; done
  echo up ;;
seed)
  # 상품 200개(order 관리자 API)와 지면 40개(SQL). 관리자는 checkout/run.sh up이 만든 계정입니다.
  TOKEN=$(curl -s -X POST localhost:$UP/api/v1/auth/tokens -H 'Content-Type: application/json' \
    -d "{\"email\":\"$ADMIN_EMAIL\",\"password\":\"$PASSWORD\"}" | jq -r .accessToken)
  EXISTING=$(docker exec $MYSQL mysql -uroot -proot -N -B --default-character-set=utf8mb4 order_db -e "SELECT COUNT(*) FROM products WHERE name LIKE '전시용 상품 %'" 2>/dev/null)
  for n in $(seq $((EXISTING + 1)) 200); do
    curl -s -o /dev/null -X POST localhost:$OP/api/v1/products -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
      -d "{\"name\":\"전시용 상품 $n\",\"price\":$((10000 + n)),\"stock\":50}"
  done
  IDS=$(docker exec $MYSQL mysql -uroot -proot -N -B --default-character-set=utf8mb4 order_db -e "SELECT id FROM products WHERE name LIKE '전시용 상품 %' ORDER BY id LIMIT 200" 2>/dev/null | tr '\n' ' ')
  python3 - "$IDS" <<'PY' | mysql_display display_db
import sys
ids = [int(x) for x in sys.argv[1].split()]
assert len(ids) == 200, f"상품 {len(ids)}개"
print("TRUNCATE exhibition_section_products; TRUNCATE exhibition_sections; TRUNCATE exhibitions;")
print("SET @start = NOW(6) - INTERVAL 1 DAY, @end = NOW(6) + INTERVAL 30 DAY;")
start, end = "@start", "@end"
section_id = 0
for page in range(1, 41):
    sections, per_section = (3, 10) if page <= 20 else (4, 50)
    print(f"INSERT INTO exhibitions(id, title, status, start_at, end_at) VALUES ({page}, '측정 지면 {page}', 'PUBLISHED', {start}, {end});")
    for section in range(sections):
        section_id += 1
        print(f"INSERT INTO exhibition_sections(id, exhibition_id, title, sort_order, status, start_at, end_at) VALUES ({section_id}, {page}, '구좌 {section}', {section}, 'PUBLISHED', {start}, {end});")
        chosen = ids[(section * per_section + page) % 200:][:per_section]
        chosen += ids[:per_section - len(chosen)]
        print("INSERT INTO exhibition_section_products(section_id, product_id, sort_order) VALUES " + ",".join(f"({section_id},{product},{position})" for position, product in enumerate(chosen)) + ";")
PY
  echo "seed ok"; curl -s -o /dev/null -w 'page1=%{http_code}\n' localhost:${DP[0]}/api/v1/display/exhibitions/1 ;;
m1)
  warm_all
  for pattern in uniform single; do
    for rate in 50 100 200 500; do
      run_k6 "m1-$pattern-$rate" $rate ${M1_SECONDS:-60} $pattern -e P99=50 -e ERR=0.001
    done
  done ;;
m2)
  warm_all
  for cards in 30 200; do
    first=$([ $cards = 30 ] && echo 1 || echo 21)
    for pattern in hot uniform; do
      for rate in 1000 2000 5000; do
        run_k6 "m2-$cards-$pattern-$rate" $rate ${M2_SECONDS:-30} $pattern -e FIRST=$first -e P99=150 -e ERR=0.005 -e MAXVUS=4000
      done
    done
  done ;;
m3)
  MODE=${2:-empty}
  warm_all
  [ $MODE = filled ] && { sleep 2; warm_all; }
  for i in 0 1; do stop_display $i; done
  [ $MODE = empty ] && docker exec $REDIS valkey-cli FLUSHALL >/dev/null
  for i in 0 1; do start_display $i; done
  for i in 0 1; do wait_display $i; done
  T0=$(now_ms)
  PROBES=()
  for id in $(seq 1 20); do
    ( until [ "$(curl -s -o /dev/null -w '%{http_code}' localhost:${DP[0]}/api/v1/display/exhibitions/$id)" = 200 ]; do sleep 0.02; done
      echo "$(( $(now_ms) - T0 ))" ) > $OUT/m3-first200-$id.txt &
    PROBES+=($!)
  done
  run_k6 "m3-$MODE-cold" ${M3_RATE:-5000} 20 uniform -e T0=$T0 -e P99=1000 -e ERR=1 -e MAXVUS=4000
  wait "${PROBES[@]}"
  echo "첫 200(ms) 20개 지면, display1: $(cat $OUT/m3-first200-*.txt | sort -n | tr '\n' ' ')" | tee -a $OUT/display-results.txt
  echo "초별 실패(시작 뒤): $(python3 -c "
import json;m=json.load(open('$OUT/m3-$MODE-cold.json'))['metrics']
print(' '.join(str(int(m.get(f'fail_s{s}',{}).get('count',0))) for s in range(20)))")" | tee -a $OUT/display-results.txt
  echo "시작 뒤 order 조회 합: $(lookups_total)" | tee -a $OUT/display-results.txt
  for port in "${MP[@]}"; do
    echo "관리 $port: $(curl -s localhost:$port/actuator/prometheus | grep -E '^display_(cache_requests|assembly)_total\{' | grep -vE ' 0\.0$' | sed -E 's/display_(cache_requests|assembly)_total//' | tr '\n' ' ')" | tee -a $OUT/display-results.txt
  done
  # 롤링 변형: 한 대만 다시 띄워(콜드) 두 대가 받는 2,000/s 안에 넣습니다.
  stop_display 0; start_display 0; wait_display 0
  T0=$(now_ms)
  run_k6 "m3-$MODE-rolling" 2000 15 uniform -e T0=$T0 -e P99=1000 -e ERR=1
  echo "롤링 초별 실패: $(python3 -c "
import json;m=json.load(open('$OUT/m3-$MODE-rolling.json'))['metrics']
print(' '.join(str(int(m.get(f'fail_s{s}',{}).get('count',0))) for s in range(15)))")" | tee -a $OUT/display-results.txt ;;
m4)
  k6 run -q -e DISPLAYS=$DISPLAYS -e USER=http://localhost:$UP -e ADMIN_EMAIL=$ADMIN_EMAIL -e ADMIN_PASSWORD=$PASSWORD -e ADMIN=http://localhost:${DP[0]} \
    -e ID=1 -e ROUNDS=${M4_ROUNDS:-100} --summary-export $OUT/m4.json tests/load/display/display-lag.js > $OUT/m4.txt 2>&1 || true
  python3 - <<PY | tee -a $OUT/display-results.txt
import json
m = json.load(open('$OUT/m4.json'))['metrics']
for name in ('edit_visible_ms', 'withdraw_visible_ms'):
    v = m[name]; print(f"M4 {name}: avg={v['avg']:.0f} p95={v['p(95)']:.0f} p99={v['p(99)']:.0f} max={v['max']:.0f}")
print("M4 post_withdraw_200:", int(m.get('post_withdraw_200', {}).get('count', 0)), "lag_timeouts:", int(m.get('lag_timeouts', {}).get('count', 0)))
PY
  ;;
m5)
  warm_all
  case "${2:?redis|order|db}" in
  redis)
    ( sleep 15; docker pause $REDIS >/dev/null; sleep 60; docker unpause $REDIS >/dev/null ) &
    INJECT=$!
    run_k6 m5-redis 1000 100 uniform -e P99=150 -e ERR=0.005 ; wait $INJECT ;;
  order)
    python3 tests/load/display/display-probe.py http://localhost:${DP[0]} 1 190 > $OUT/m5-order-probe.txt &
    PROBE=$!
    ( sleep 10; kill -STOP $(cat $OUT/order.pid); sleep 150; kill -CONT $(cat $OUT/order.pid) ) &
    INJECT=$!
    run_k6 m5-order 500 180 uniform -e P99=150 -e ERR=0.005 ; wait $PROBE $INJECT
    echo "== m5-order probe(첫 줄부터 상태가 바뀔 때만)"; cat $OUT/m5-order-probe.txt | tee -a $OUT/display-results.txt ;;
  db)
    mysql_display display_db -e "UPDATE exhibitions SET status='SUSPENDED', content_version = content_version + 1 WHERE id = 2"
    python3 tests/load/display/display-probe.py http://localhost:${DP[0]} 2 70 > $OUT/m5-db-probe-withdrawn.txt &
    PROBE1=$!
    python3 tests/load/display/display-probe.py http://localhost:${DP[1]} 3 70 > $OUT/m5-db-probe-live.txt &
    PROBE2=$!
    ( sleep 5; docker pause $DISPLAY_MYSQL >/dev/null; sleep 30; docker unpause $DISPLAY_MYSQL >/dev/null ) &
    INJECT=$!
    wait $PROBE1 $PROBE2 $INJECT
    echo "== m5-db 철회한 지면(2번)"; cat $OUT/m5-db-probe-withdrawn.txt | tee -a $OUT/display-results.txt
    echo "== m5-db 공개 중 지면(3번)"; cat $OUT/m5-db-probe-live.txt | tee -a $OUT/display-results.txt ;;
  esac ;;
m6)
  for n in 1 2 3; do
    tests/load/checkout/run.sh k6 30 > /dev/null; cp $OUT/rate30-hot0.json $OUT/m6-base$n.json
  done
  for i in 0 1; do stop_display $i; done; docker exec $REDIS valkey-cli FLUSHALL >/dev/null
  for i in 0 1; do start_display $i; done; for i in 0 1; do wait_display $i; done
  ( run_k6 m6-display 5000 40 uniform -e P99=150 -e ERR=0.005 -e MAXVUS=4000 ) &
  STORM=$!
  tests/load/checkout/run.sh k6 30 > /dev/null; cp $OUT/rate30-hot0.json $OUT/m6-with-display.json; wait $STORM
  python3 - <<PY | tee -a $OUT/display-results.txt
import json
def p99(path):
    return json.load(open(path))['metrics']['http_req_duration']['p(99)']
base = [p99(f'$OUT/m6-base{n}.json') for n in (1, 2, 3)]
with_display = p99('$OUT/m6-with-display.json')
print(f"M6 주문 흐름 p99 기준값 {', '.join(f'{v:.0f}ms' for v in base)} / display 5,000/s 추가 {with_display:.0f}ms (기준 평균 대비 {with_display / (sum(base) / 3) * 100 - 100:+.0f}%)")
PY
  ;;
down)
  for i in 0 1; do [ -f $OUT/display$i.pid ] && kill "$(cat $OUT/display$i.pid)" 2>/dev/null || true; done
  docker rm -f $DISPLAY_MYSQL $REDIS >/dev/null 2>&1 || true
  echo down ;;
*) sed -n 2,12p "$0"; exit 1 ;;
esac
