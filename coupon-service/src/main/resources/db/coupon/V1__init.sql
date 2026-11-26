CREATE TABLE coupon_templates (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    name             VARCHAR(100) NOT NULL,
    discount_type    VARCHAR(10)  NOT NULL, -- FIXED(원) / RATE(%)
    discount_value   BIGINT       NOT NULL,
    max_discount     BIGINT       NULL,     -- 정률의 최대 할인 금액(예: 10%, 최대 5,000원)
    min_order_amount BIGINT       NOT NULL,
    max_issue_count  INT          NOT NULL,
    valid_days       INT          NOT NULL
);

-- 발급의 핫로우. 49: 이 행을 FOR UPDATE로 잡고 잔량·기존 발급을 판정합니다.
CREATE TABLE coupon_template_stats (
    template_id BIGINT PRIMARY KEY,
    issue_count INT NOT NULL
);

-- 지금 누가 쥐고 있나
CREATE TABLE user_coupons (
    id                BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id           BIGINT       NOT NULL,
    template_id       BIGINT       NOT NULL,
    status            VARCHAR(10)  NOT NULL, -- ISSUED / RESERVED / USED (EXPIRED는 읽을 때 expires_at으로 판정)
    holder_attempt_id VARCHAR(64)  NULL,
    expires_at        DATETIME(6)  NOT NULL,
    source            VARCHAR(20)  NOT NULL, -- ISSUE / COMPENSATION
    issue_key         VARCHAR(64)  NULL,     -- 최초 발급 = user_id:template_id, 보상 = NULL
    source_usage_id   VARCHAR(140) NULL,     -- 보상 쿠폰의 원 사용 건
    issued_at         DATETIME(6)  NOT NULL,
    UNIQUE KEY uk_issue_key (issue_key),
    UNIQUE KEY uk_source_usage (source_usage_id),
    KEY ix_user (user_id)
);

-- 이 결제 시도에 쿠폰을 어떻게 썼나. usage_id = {paymentAttemptId}_{userCouponId}
CREATE TABLE coupon_usages (
    usage_id           VARCHAR(140) PRIMARY KEY,
    order_id           BIGINT       NULL, -- 묘비(예약 없이 온 해제)는 모름
    payment_attempt_id VARCHAR(64)  NOT NULL,
    user_coupon_id     BIGINT       NOT NULL,
    status             VARCHAR(20)  NOT NULL,
    discount_amount    BIGINT       NULL,
    updated_at         DATETIME(6)  NOT NULL,
    UNIQUE KEY uk_attempt_coupon (payment_attempt_id, user_coupon_id)
);

-- 각 명령에 뭐라고 답했나
CREATE TABLE coupon_usage_commands (
    usage_id        VARCHAR(140) NOT NULL,
    seq             INT          NOT NULL,
    command         VARCHAR(10)  NOT NULL,
    request_hash    CHAR(64)     NOT NULL,
    response_status INT          NOT NULL,
    response_body   TEXT         NOT NULL,
    created_at      DATETIME(6)  NOT NULL,
    PRIMARY KEY (usage_id, seq)
);
