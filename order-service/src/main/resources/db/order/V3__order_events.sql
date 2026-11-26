-- 주문 사건(결제됨·취소됨 등). 받는 쪽이 여럿(알림, 이후 정산·통계)이고 답을 기다리지 않으므로 Kafka로 발행합니다.
-- 쿠폰 명령(outbox)과 달리 응답이 사가를 바꾸지 않습니다. 상태 변경과 같은 트랜잭션에 기록합니다.
CREATE TABLE order_events (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    event_id        CHAR(36)     NOT NULL,
    order_id        BIGINT       NOT NULL,
    user_id         BIGINT       NOT NULL,
    type            VARCHAR(40)  NOT NULL,
    payload         TEXT         NOT NULL,
    status          VARCHAR(10)  NOT NULL, -- PENDING / SENDING / PUBLISHED
    attempts        INT          NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(6)  NOT NULL,
    lease_token     VARCHAR(36)  NULL,
    lease_until     DATETIME(6)  NULL,
    created_at      DATETIME(6)  NOT NULL,
    UNIQUE KEY uk_event (event_id),
    KEY ix_order (order_id, status, id),
    KEY ix_pending (status, next_attempt_at)
);
