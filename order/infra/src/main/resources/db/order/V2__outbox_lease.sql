-- 릴레이를 "집기 → (커밋) → HTTP → 결과 기록"으로 나누기 위한 임대(lease).
-- SENDING 행은 lease_until이 지나면 다른 작업자가 다시 집을 수 있습니다(보내던 작업자가 죽은 경우).
-- 쿠폰 서비스 명령은 멱등이라 두 번 보내도 안전하고, 결과 기록은 lease_token이 맞을 때만 반영됩니다.
ALTER TABLE outbox
    ADD COLUMN lease_token VARCHAR(36) NULL,
    ADD COLUMN lease_until DATETIME(6) NULL;
