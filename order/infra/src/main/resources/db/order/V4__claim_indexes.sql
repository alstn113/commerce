-- 집기 쿼리가 "상태가 PENDING인 행을 id 순서로"를 인덱스만으로 찾게 합니다.
-- 측정: 없을 때는 50건을 집으려고 PK로 15,049행(발행 끝난 행 포함)을 훑었습니다(3.9ms → 0.21ms, EXPLAIN ANALYZE).
ALTER TABLE order_events ADD KEY ix_status_id (status, id);
ALTER TABLE outbox ADD KEY ix_status_id (status, id);
