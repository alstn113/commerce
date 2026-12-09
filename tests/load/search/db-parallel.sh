#!/usr/bin/env bash
# DB 검색 질의 하나를 PARALLEL개 세션에서 동시에 REPEATS번씩 돌려 질의당 평균 시간(ms)을 본다. 병렬 수를 늘려도 시간이 그대로면 병렬로 확장되고,
# 병렬 수에 비례해 늘면 서로를 기다리는(직렬화되는) 질의입니다.
# 사용: tests/load/search/db-parallel.sh MYSQL_CONTAINER KIND PARALLEL [REPEATS=10]
#   KIND: fulltext(가장 흔한 낱말 노트북, FULLTEXT) | like_absent(없는 낱말 LIKE, 판매 중 전체 스캔)
# 전제: seed-products.sql로 50만 건 시드가 들어 있어야 합니다. 시작 부하(uptime)를 함께 적어 두세요.
set -euo pipefail
MYSQL=$1; KIND=$2; PARALLEL=$3; REPEATS=${4:-10}
SELLABLE="(SELECT MAX(skus.available_quantity) FROM skus WHERE skus.product_id = products.id AND skus.status = 'ON_SALE') > 0"
case "$KIND" in
  fulltext) CONDITION="MATCH(name) AGAINST ('\"노트북\"' IN BOOLEAN MODE) AND status = 'ON_SALE' AND $SELLABLE" ;;
  like_absent) CONDITION="status = 'ON_SALE' AND $SELLABLE AND name LIKE '%존재하지않는낱말%'" ;;
  *) echo "KIND는 fulltext 또는 like_absent" >&2; exit 1 ;;
esac
run() { docker exec -i "$MYSQL" mysql -uroot -proot -N --default-character-set=utf8mb4 order_db 2>/dev/null; }
run <<SQL
DROP PROCEDURE IF EXISTS parallel_loop;
DELIMITER //
CREATE PROCEDURE parallel_loop(IN runs INT)
BEGIN
    DECLARE counter INT DEFAULT 0;
    WHILE counter < runs DO
        SELECT COUNT(*) INTO @parallel_rows FROM (SELECT id FROM products WHERE $CONDITION ORDER BY id DESC LIMIT 20) AS page;
        SET counter = counter + 1;
    END WHILE;
END//
DELIMITER ;
SQL
uptime
for _ in $(seq 1 "$PARALLEL"); do
  echo "SET @started = SYSDATE(6); CALL parallel_loop($REPEATS); SELECT ROUND(TIMESTAMPDIFF(MICROSECOND, @started, SYSDATE(6)) / 1000 / $REPEATS, 1);" | run &
done
wait
echo "DROP PROCEDURE parallel_loop;" | run
