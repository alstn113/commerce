#!/usr/bin/env bash
# 인기 조회 측정용 스냅샷을 랭킹 Redis에 직접 쓴다. DB의 판매 중 상품 앞쪽 100개를 담고 builtAt을 지금에서 AGE초 전으로 둔다.
# 사용: tests/load/popular/popular-snapshot.sh REDIS_CONTAINER MYSQL_CONTAINER [AGE=0] [SOFT=600] [HARD_TTL=60]
#   AGE: 만든 지 몇 초 된 스냅샷으로 둘지(hardTtl 넘김 시험은 45 같은 값)   SOFT: 신선하게 볼 초(softUntil = builtAt + SOFT)
# catalog는 --spring.profiles.active=local --commerce.jobs-enabled=false로 띄워 스케줄러가 이 키를 덮어쓰지 않게 합니다. 쓴 뒤 키 TTL은 hardTtl에서 AGE를 뺀 값입니다.
set -euo pipefail
REDIS=$1; MYSQL=$2; AGE=${3:-0}; SOFT=${4:-600}; HARD_TTL=${5:-60}
KEY='catalog:ranking:{popular}:snapshot:v1'
BODY=$(docker exec "$MYSQL" mysql -uroot -proot -N -B --default-character-set=utf8mb4 order_db -e \
  "SELECT JSON_ARRAYAGG(JSON_OBJECT('productId', id, 'name', name, 'price', price)) FROM (SELECT id, name, representative_amount AS price FROM products WHERE status = 'ON_SALE' ORDER BY id LIMIT 100) AS top" 2>/dev/null)
NOW_MS=$(($(date +%s) * 1000))
BUILT=$((NOW_MS - AGE * 1000))
SOFT_UNTIL=$((BUILT + SOFT * 1000))
docker exec "$REDIS" valkey-cli DEL "$KEY" > /dev/null
docker exec "$REDIS" valkey-cli HSET "$KEY" builtAt "$BUILT" softUntil "$SOFT_UNTIL" body "$BODY" > /dev/null
docker exec "$REDIS" valkey-cli PEXPIRE "$KEY" $(((HARD_TTL - AGE) * 1000)) > /dev/null
echo "snapshot written: builtAt=$BUILT age=${AGE}s softUntil=+${SOFT}s ttl=$((HARD_TTL - AGE))s items=100"
