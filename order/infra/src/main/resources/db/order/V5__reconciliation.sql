-- 사용자당 결제 대기 주문 하나(새 주문이 이전 PENDING을 대체)
ALTER TABLE orders ADD KEY ix_user_status (user_id, status);

-- 대사가 "우리가 승인을 기록했나"를 판단하는 기준 시각
ALTER TABLE payment_attempts ADD COLUMN approved_at DATETIME(6) NULL, ADD KEY ix_approved (approved_at);
ALTER TABLE order_units ADD KEY ix_canceled (canceled_at);

-- 대사 실행과 불일치 기록. 일치한 건은 남기지 않고 개수만 셉니다.
CREATE TABLE reconciliation_runs (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    kind        VARCHAR(20)  NOT NULL, -- TRANSACTION / SETTLEMENT
    window_from DATETIME(6)  NOT NULL,
    window_to   DATETIME(6)  NOT NULL,
    started_at  DATETIME(6)  NOT NULL,
    finished_at DATETIME(6)  NULL,
    checked     INT          NULL,
    mismatched  INT          NULL,
    summary     VARCHAR(500) NULL
);

CREATE TABLE reconciliation_items (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    run_id     BIGINT        NOT NULL,
    attempt_id VARCHAR(64)   NOT NULL,
    issue      VARCHAR(30)   NOT NULL,
    ours       VARCHAR(500)  NOT NULL,
    pg         VARCHAR(500)  NOT NULL,
    action     VARCHAR(200)  NOT NULL,
    created_at DATETIME(6)   NOT NULL,
    KEY ix_run (run_id),
    KEY ix_attempt (attempt_id)
);
