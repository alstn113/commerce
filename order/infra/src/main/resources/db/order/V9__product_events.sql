-- 상품 변경 사건(outbox). 상품 UPDATE와 같은 트랜잭션에 기록하고 릴레이가 product-events 토픽으로 발행합니다.
-- 같은 상품의 사건은 상품 행 잠금 아래에서 기록되므로 id 순서와 version 순서가 같고, UNIQUE가 같은 버전의 두 번 기록을 막습니다.
CREATE TABLE product_events (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    event_id        CHAR(36)    NOT NULL,
    product_id      BIGINT      NOT NULL,
    version         BIGINT      NOT NULL,
    type            VARCHAR(30) NOT NULL,
    payload         TEXT        NOT NULL,
    status          VARCHAR(10) NOT NULL, -- PENDING / SENDING / PUBLISHED
    attempts        INT         NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(6) NOT NULL,
    lease_token     VARCHAR(36) NULL,
    lease_until     DATETIME(6) NULL,
    created_at      DATETIME(6) NOT NULL,
    UNIQUE KEY uk_event (event_id),
    UNIQUE KEY uk_product_version (product_id, version),
    KEY ix_product (product_id, status, id),
    KEY ix_status_id (status, id)
);
