-- 받은 사건. event_id가 PK라 같은 사건을 두 번 받아도 한 번만 들어갑니다(Kafka는 "적어도 한 번").
CREATE TABLE inbox (
    event_id    CHAR(36)    PRIMARY KEY,
    order_id    BIGINT      NOT NULL,
    type        VARCHAR(40) NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    received_at DATETIME(6) NOT NULL,
    seq         BIGINT      AUTO_INCREMENT UNIQUE -- 받은 순서(테스트·추적용)
);

-- 보낼 알림. 업체 호출은 소비와 분리해서, 업체가 느려도 파티션 소비가 막히지 않게 합니다.
CREATE TABLE notifications (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    event_id        CHAR(36)     NOT NULL,
    user_id         BIGINT       NOT NULL,
    order_id        BIGINT       NOT NULL,
    type            VARCHAR(40)  NOT NULL,
    message         VARCHAR(500) NOT NULL,
    status          VARCHAR(10)  NOT NULL, -- PENDING / SENDING / SENT / DEAD
    attempts        INT          NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(6)  NOT NULL,
    lease_token     VARCHAR(36)  NULL,
    lease_until     DATETIME(6)  NULL,
    sent_at         DATETIME(6)  NULL,
    last_error      VARCHAR(200) NULL,
    UNIQUE KEY uk_event (event_id),
    KEY ix_pending (status, next_attempt_at),
    KEY ix_user (user_id)
);
