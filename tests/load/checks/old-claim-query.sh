#!/usr/bin/env bash
# outbox 집기 쿼리 옛·새 모양 비교(옛 E5): 옛 쿼리(OR + ORDER BY id LIMIT 50, (status, id) 인덱스 없음)를 발행 끝난 행 1만·10만 뒤에 EXPLAIN ANALYZE.
# SQL만이라 MySQL 컨테이너 하나. 같은 쿼리를 7번 재서 중앙값(웜 캐시)을 봄. 새 쿼리((status,id) 인덱스·상태별 두 쿼리)도 같이 잼.
source "$(dirname "$0")/lib.sh"
PEND=${PEND:-3000} # 발행 끝난 행 뒤에 쌓인 PENDING 백로그 수(옵티마이저는 이 값에 따라 PK 순 훑기와 idx_order_outbox_events_status_next_attempt_at 범위 훑기 중 고름)
D=$OUT/old-claim-query-pend$PEND; mkdir -p $D
trap 'docker rm -f load-checks-mysql >/dev/null 2>&1' EXIT
docker rm -f load-checks-mysql >/dev/null 2>&1
docker run -d --name load-checks-mysql -e MYSQL_ROOT_PASSWORD=root -e MYSQL_DATABASE=order_db -p 127.0.0.1:3307:3306 $MYSQL_IMAGE --max-connections=100 >/dev/null
until q -e "SELECT 1" >/dev/null; do sleep 2; done; sleep 5
SCHEMA=$APPS/order/infra/src/main/resources/db/migration/V1__init.sql
OLD="SELECT e.id, e.order_id, e.payload, e.attempts FROM order_outbox_events e
 WHERE ((e.status = 'PENDING' AND e.next_attempt_at <= NOW(6)) OR (e.status = 'SENDING' AND e.lease_until <= NOW(6)))
 AND NOT EXISTS (SELECT 1 FROM order_outbox_events p WHERE p.order_id = e.order_id AND p.id < e.id AND p.status <> 'PUBLISHED')
 ORDER BY e.id LIMIT 50 FOR UPDATE SKIP LOCKED"
NEWP="SELECT e.id, e.order_id, e.payload, e.attempts FROM order_outbox_events e
 WHERE e.status = 'PENDING' AND e.next_attempt_at <= NOW(6)
 AND NOT EXISTS (SELECT 1 FROM order_outbox_events p WHERE p.order_id = e.order_id AND p.id < e.id AND p.status <> 'PUBLISHED')
 ORDER BY e.id LIMIT 50 FOR UPDATE SKIP LOCKED"
for N in 10000 100000; do
  q order_db -e "DROP TABLE IF EXISTS order_outbox_events"
  awk '/^CREATE TABLE order_outbox_events/,/^\);/' $SCHEMA | docker exec -i load-checks-mysql mysql -uroot -proot order_db 2>/dev/null
  q order_db -e "ALTER TABLE order_outbox_events DROP INDEX idx_order_outbox_events_status_id"
  q order_db -e "SET SESSION cte_max_recursion_depth = 200000;
    INSERT INTO order_outbox_events (event_id, order_id, user_id, type, payload, status, attempts, next_attempt_at, created_at)
    WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < $N)
    SELECT UUID(), i, i, 'PAYMENT_COMPLETED', REPEAT('x', 200), 'PUBLISHED', 1, NOW(6), NOW(6) FROM n;
    INSERT INTO order_outbox_events (event_id, order_id, user_id, type, payload, status, attempts, next_attempt_at, created_at)
    WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < $PEND)
    SELECT UUID(), $N + i, i, 'PAYMENT_COMPLETED', REPEAT('x', 200), 'PENDING', 0, NOW(6) - INTERVAL 1 SECOND, NOW(6) FROM n;
    ANALYZE TABLE order_outbox_events;"
  for pass in old new; do
    [ $pass = new ] && q order_db -e "ALTER TABLE order_outbox_events ADD KEY idx_order_outbox_events_status_id (status, id)"
    : > $D/n$N-$pass.txt
    for r in 1 2 3 4 5 6 7; do
      if [ $pass = old ]; then SQLTXT="$OLD"; else SQLTXT="$NEWP"; fi
      q --raw order_db -e "START TRANSACTION; EXPLAIN ANALYZE $SQLTXT; ROLLBACK;" >> $D/n$N-$pass.txt
    done
  done
done
for f in $D/n*-*.txt; do
  echo "== $(basename $f .txt)"
  # 각 판의 맨 윗줄(전체 쿼리) actual time 끝값(ms)만 모아 중앙값
  grep -E "^-> (Limit|Sort)" $f | grep -o "actual time=[0-9.]*\.\.[0-9.]*" | sed 's/.*\.\.//' | sort -n | awk '{a[NR]=$1} END {printf "총 %d회, 중앙값 %s ms (최소 %s 최대 %s)\n", NR, a[int((NR+1)/2)], a[1], a[NR]}'
done | tee $D/summary.txt
