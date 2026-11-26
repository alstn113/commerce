CREATE TABLE products (
    id    BIGINT AUTO_INCREMENT PRIMARY KEY,
    name  VARCHAR(100) NOT NULL,
    price BIGINT       NOT NULL,
    stock INT          NOT NULL
);

-- 장바구니에는 가격을 저장하지 않습니다. 가격은 주문을 만들 때 상품에서 다시 읽습니다.
CREATE TABLE cart_items (
    user_id    BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    quantity   INT    NOT NULL,
    PRIMARY KEY (user_id, product_id)
);

CREATE TABLE orders (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id             BIGINT      NOT NULL,
    status              VARCHAR(20) NOT NULL, -- PENDING / PAYING / PAID / HOLD / CANCELED / EXPIRED
    total_amount        BIGINT      NOT NULL,
    discount_amount     BIGINT      NOT NULL DEFAULT 0,
    paid_amount         BIGINT      NOT NULL DEFAULT 0,
    active_attempt_id   VARCHAR(64) NULL,     -- PAYING 전이와 함께 고정
    pay_deadline        DATETIME(6) NOT NULL,
    created_at          DATETIME(6) NOT NULL,
    cancel_completed_at DATETIME(6) NULL,
    cancel_fault        VARCHAR(10) NULL,
    coupon_result       VARCHAR(20) NULL,     -- restore 응답(RESTORED / NOT_RESTORED / COMPENSATED / RELEASED)
    KEY ix_status_deadline (status, pay_deadline)
);

CREATE TABLE order_items (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id   BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    unit_price BIGINT NOT NULL, -- 주문 시점 가격 스냅샷
    quantity   INT    NOT NULL,
    KEY ix_order (order_id)
);

-- 수량 하나 = 한 행. 부분 취소는 이 행에 저장된 실결제액(paid)만 환불합니다.
CREATE TABLE order_units (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id    BIGINT      NOT NULL,
    item_id     BIGINT      NOT NULL,
    product_id  BIGINT      NOT NULL,
    unit_price  BIGINT      NOT NULL,
    discount    BIGINT      NOT NULL DEFAULT 0,
    paid        BIGINT      NOT NULL,
    canceled_at DATETIME(6) NULL,
    KEY ix_order (order_id)
);

-- 결제 시도. id = paymentAttemptId = 토스 orderId = PG 멱등키.
CREATE TABLE payment_attempts (
    id             VARCHAR(64)  PRIMARY KEY,
    order_id       BIGINT       NOT NULL,
    status         VARCHAR(20)  NOT NULL, -- RESERVING / READY / PAYING / UNKNOWN / APPROVED / RELEASING / CLOSED / CANCELED / MANUAL_REVIEW
    payment_key    VARCHAR(200) NULL,     -- 토스 결제창 성공 뒤 받은 키. PAYING 전이 때 저장
    user_coupon_id BIGINT       NULL,
    usage_id       VARCHAR(140) NULL,
    discount       BIGINT       NOT NULL DEFAULT 0,
    amount         BIGINT       NULL,     -- 승인 요청 금액, PAYING 전이 때 고정
    created_at     DATETIME(6)  NOT NULL,
    updated_at     DATETIME(6)  NOT NULL,
    KEY ix_order (order_id),
    KEY ix_usage (usage_id),
    KEY ix_status (status, updated_at)
);

-- 쿠폰 서비스로 보낼 명령. 주문 상태 변경과 같은 트랜잭션에 씁니다.
CREATE TABLE outbox (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id        BIGINT       NOT NULL,
    command         VARCHAR(10)  NOT NULL, -- confirm / release / restore
    usage_id        VARCHAR(140) NOT NULL,
    payload         TEXT         NOT NULL,
    status          VARCHAR(10)  NOT NULL, -- PENDING / DONE / FAILED
    attempts        INT          NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(6)  NOT NULL,
    last_result     VARCHAR(200) NULL,
    created_at      DATETIME(6)  NOT NULL,
    KEY ix_pending (status, next_attempt_at)
);
