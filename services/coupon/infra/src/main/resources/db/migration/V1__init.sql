CREATE TABLE coupon_templates (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    name             VARCHAR(100) NOT NULL,
    discount_type    VARCHAR(10)  NOT NULL,
    discount_value   BIGINT       NOT NULL,
    max_discount     BIGINT       NULL,
    min_order_amount BIGINT       NOT NULL,
    max_issue_count  INT          NOT NULL,
    valid_days       INT          NOT NULL,
    first_come       BOOLEAN      NOT NULL DEFAULT FALSE,
    waiting_room     BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at       DATETIME(6)  NOT NULL
);

CREATE TABLE coupon_template_stats (
    template_id BIGINT PRIMARY KEY,
    issue_count INT    NOT NULL
);

CREATE TABLE user_coupons (
    id                BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id           BIGINT       NOT NULL,
    template_id       BIGINT       NOT NULL,
    status            VARCHAR(10)  NOT NULL,
    holder_attempt_id VARCHAR(64)  NULL,
    expires_at        DATETIME(6)  NOT NULL,
    source            VARCHAR(20)  NOT NULL,
    issue_key         VARCHAR(64)  NULL,
    source_usage_id   VARCHAR(140) NULL,
    issued_at         DATETIME(6)  NOT NULL,
    CONSTRAINT chk_user_coupons_source_key CHECK (
        (source = 'ISSUE' AND issue_key IS NOT NULL)
        OR (source = 'COMPENSATION' AND source_usage_id IS NOT NULL)
    ),
    UNIQUE KEY uk_user_coupons_issue_key (issue_key),
    UNIQUE KEY uk_user_coupons_source_usage_id (source_usage_id),
    KEY idx_user_coupons_user_id (user_id)
);

CREATE TABLE coupon_usages (
    usage_id           VARCHAR(140) PRIMARY KEY,
    order_id           BIGINT       NULL,
    payment_attempt_id VARCHAR(64)  NOT NULL,
    user_coupon_id     BIGINT       NOT NULL,
    status             VARCHAR(20)  NOT NULL,
    discount_amount    BIGINT       NULL,
    updated_at         DATETIME(6)  NOT NULL,
    UNIQUE KEY uk_coupon_usages_payment_attempt_id_user_coupon_id (payment_attempt_id, user_coupon_id),
    KEY idx_coupon_usages_status_updated_at (status, updated_at)
);

CREATE TABLE coupon_usage_commands (
    usage_id        VARCHAR(140) NOT NULL,
    sequence        INT          NOT NULL,
    command         VARCHAR(10)  NOT NULL,
    request_hash    CHAR(64)     NOT NULL,
    response_status INT          NOT NULL,
    response_body   TEXT         NOT NULL,
    created_at      DATETIME(6)  NOT NULL,
    PRIMARY KEY (usage_id, sequence)
);

CREATE TABLE first_come_entries (
    template_id     BIGINT      NOT NULL,
    user_id         BIGINT      NOT NULL,
    status          VARCHAR(10) NOT NULL,
    user_coupon_id  BIGINT      NULL,
    accepted_at     DATETIME(6) NULL,
    decided_at      DATETIME(6) NULL,
    republish_count INT         NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(6) NULL,
    PRIMARY KEY (template_id, user_id),
    KEY idx_first_come_entries_status_accepted_at (status, accepted_at),
    KEY idx_first_come_entries_status_next_attempt_at (status, next_attempt_at)
);

CREATE TABLE shedlock (
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMP(3) NOT NULL,
    locked_at  TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    locked_by  VARCHAR(255) NOT NULL
);
