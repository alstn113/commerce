-- 왜: 외래 키를 두지 않습니다. 자식 행을 쓸 때 부모 행에 공유 잠금이 걸려 주문, 결제 시도, 상품 순서의 잠금이 어긋납니다
CREATE TABLE products (
    id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
    name                  VARCHAR(100) NOT NULL,
    category              VARCHAR(40)  NOT NULL DEFAULT 'uncategorized',
    representative_amount BIGINT       NOT NULL,
    first_option_name     VARCHAR(20)  NULL,
    second_option_name    VARCHAR(20)  NULL,
    status                VARCHAR(10)  NOT NULL DEFAULT 'ON_SALE',
    version               BIGINT       NOT NULL DEFAULT 1,
    updated_at            DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT chk_products_representative_amount CHECK (representative_amount > 0),
    CONSTRAINT chk_products_option_names CHECK (first_option_name IS NOT NULL OR second_option_name IS NULL),
    KEY idx_products_status_id (status, id),
    KEY idx_products_status_category_id (status, category, id),
    FULLTEXT KEY ft_products_name (name) WITH PARSER ngram
);

CREATE TABLE skus (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    product_id          BIGINT      NOT NULL,
    first_option_value  VARCHAR(40) NOT NULL DEFAULT '',
    second_option_value VARCHAR(40) NOT NULL DEFAULT '',
    price_amount        BIGINT      NOT NULL,
    stock               INT         NOT NULL,
    status              VARCHAR(10) NOT NULL DEFAULT 'ON_SALE',
    product_status      VARCHAR(10) NOT NULL,
    updated_at          DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT chk_skus_price_amount CHECK (price_amount BETWEEN 1 AND 100000000),
    CONSTRAINT chk_skus_stock CHECK (stock BETWEEN 0 AND 10000000),
    CONSTRAINT chk_skus_options CHECK (first_option_value <> '' OR second_option_value = ''),
    UNIQUE KEY uk_skus_product_id_first_option_value_second_option_value (
        product_id, first_option_value, second_option_value
    )
);

CREATE TABLE carts (
    user_id BIGINT PRIMARY KEY
);

CREATE TABLE cart_items (
    user_id  BIGINT NOT NULL,
    sku_id   BIGINT NOT NULL,
    quantity INT    NOT NULL,
    PRIMARY KEY (user_id, sku_id),
    CONSTRAINT chk_cart_items_quantity CHECK (quantity >= 0)
);

CREATE TABLE checkouts (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id         BIGINT      NOT NULL,
    status          VARCHAR(10) NOT NULL,
    total_amount    BIGINT      NOT NULL,
    discount_amount BIGINT      NOT NULL DEFAULT 0,
    user_coupon_id  BIGINT      NULL,
    order_id        BIGINT      NULL,
    expires_at      DATETIME(6) NOT NULL,
    created_at      DATETIME(6) NOT NULL,
    CONSTRAINT chk_checkouts_amounts CHECK (
        total_amount > 0 AND discount_amount >= 0 AND discount_amount < total_amount
    ),
    CONSTRAINT chk_checkouts_coupon CHECK (user_coupon_id IS NOT NULL OR discount_amount = 0),
    KEY idx_checkouts_expires_at (expires_at)
);

CREATE TABLE checkout_items (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    checkout_id    BIGINT       NOT NULL,
    sku_id         BIGINT       NOT NULL,
    product_name   VARCHAR(100) NOT NULL,
    option_summary VARCHAR(128) NOT NULL DEFAULT '',
    unit_price     BIGINT       NOT NULL,
    quantity       INT          NOT NULL,
    CONSTRAINT chk_checkout_items_quantity CHECK (quantity > 0),
    CONSTRAINT chk_checkout_items_unit_price CHECK (unit_price > 0),
    UNIQUE KEY uk_checkout_items_checkout_id_sku_id (checkout_id, sku_id)
);

CREATE TABLE orders (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id             BIGINT      NOT NULL,
    checkout_id         BIGINT      NOT NULL,
    status              VARCHAR(20) NOT NULL,
    total_amount        BIGINT      NOT NULL,
    discount_amount     BIGINT      NOT NULL DEFAULT 0,
    paid_amount         BIGINT      NOT NULL DEFAULT 0,
    active_attempt_id   VARCHAR(64) NULL,
    pay_deadline        DATETIME(6) NOT NULL,
    created_at          DATETIME(6) NOT NULL,
    cancel_completed_at DATETIME(6) NULL,
    cancel_fault        VARCHAR(10) NULL,
    coupon_result       VARCHAR(20) NULL,
    item_count          INT         NOT NULL,
    representative_name VARCHAR(100) NOT NULL,
    canceled_unit_count INT         NOT NULL DEFAULT 0,
    canceled_amount     BIGINT      NOT NULL DEFAULT 0,
    CONSTRAINT chk_orders_amounts CHECK (
        total_amount >= 0 AND discount_amount >= 0 AND paid_amount >= 0 AND canceled_amount >= 0
    ),
    CONSTRAINT chk_orders_counts CHECK (item_count > 0 AND canceled_unit_count >= 0),
    UNIQUE KEY uk_orders_checkout_id (checkout_id),
    KEY idx_orders_status_pay_deadline (status, pay_deadline),
    KEY idx_orders_user_id_status (user_id, status),
    KEY idx_orders_user_id_id (user_id, id),
    KEY idx_orders_active_attempt_id (active_attempt_id)
);

CREATE TABLE order_items (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id       BIGINT       NOT NULL,
    sku_id         BIGINT       NOT NULL,
    product_id     BIGINT       NOT NULL,
    product_name   VARCHAR(100) NOT NULL,
    option_summary VARCHAR(128) NOT NULL DEFAULT '',
    unit_price     BIGINT       NOT NULL,
    quantity       INT          NOT NULL,
    CONSTRAINT chk_order_items_quantity CHECK (quantity > 0),
    CONSTRAINT chk_order_items_unit_price CHECK (unit_price > 0),
    KEY idx_order_items_order_id (order_id)
);

CREATE TABLE order_units (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id        BIGINT      NOT NULL,
    item_id         BIGINT      NOT NULL,
    sku_id          BIGINT      NOT NULL,
    product_id      BIGINT      NOT NULL,
    unit_price      BIGINT      NOT NULL,
    discount_amount BIGINT      NOT NULL DEFAULT 0,
    paid_amount     BIGINT      NOT NULL,
    canceled_at     DATETIME(6) NULL,
    CONSTRAINT chk_order_units_amounts CHECK (
        unit_price > 0 AND discount_amount >= 0 AND paid_amount >= 0 AND paid_amount + discount_amount = unit_price
    ),
    KEY idx_order_units_order_id (order_id),
    KEY idx_order_units_canceled_at (canceled_at)
);

CREATE TABLE payment_attempts (
    id              VARCHAR(64)  PRIMARY KEY,
    order_id        BIGINT       NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    payment_key     VARCHAR(200) NULL,
    user_coupon_id  BIGINT       NULL,
    usage_id        VARCHAR(140) NULL,
    discount_amount BIGINT       NOT NULL DEFAULT 0,
    amount          BIGINT       NULL,
    approved_at     DATETIME(6)  NULL,
    created_at      DATETIME(6)  NOT NULL,
    updated_at      DATETIME(6)  NOT NULL,
    KEY idx_payment_attempts_order_id (order_id),
    KEY idx_payment_attempts_usage_id (usage_id),
    KEY idx_payment_attempts_status_updated_at (status, updated_at),
    KEY idx_payment_attempts_approved_at (approved_at)
);

CREATE TABLE pg_cancel_requests (
    idempotency_key VARCHAR(100) PRIMARY KEY,
    attempt_id      VARCHAR(64)  NOT NULL,
    payment_key     VARCHAR(200) NOT NULL,
    amount          BIGINT       NOT NULL,
    reason          VARCHAR(200) NOT NULL,
    requested_at    DATETIME(6)  NOT NULL,
    completed_at    DATETIME(6)  NULL,
    record_count    INT          NOT NULL DEFAULT 1
);

CREATE TABLE order_cancel_requests (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id        BIGINT       NOT NULL,
    user_id         BIGINT       NOT NULL,
    idempotency_key VARCHAR(64)  NOT NULL,
    fingerprint     VARCHAR(64)  NOT NULL,
    unit_ids        TEXT         NOT NULL,
    refund_amount   BIGINT       NULL,
    created_at      DATETIME(6)  NOT NULL,
    CONSTRAINT chk_order_cancel_requests_refund_amount CHECK (refund_amount IS NULL OR refund_amount >= 0),
    UNIQUE KEY uk_order_cancel_requests_order_id_idempotency_key (order_id, idempotency_key)
);

CREATE TABLE coupon_commands (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id        BIGINT       NOT NULL,
    command         VARCHAR(10)  NOT NULL,
    usage_id        VARCHAR(140) NOT NULL,
    payload         TEXT         NOT NULL,
    status          VARCHAR(10)  NOT NULL,
    attempts        INT          NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(6)  NOT NULL,
    last_result     VARCHAR(200) NULL,
    lease_token     VARCHAR(36)  NULL,
    lease_until     DATETIME(6)  NULL,
    created_at      DATETIME(6)  NOT NULL,
    KEY idx_coupon_commands_status_next_attempt_at (status, next_attempt_at),
    KEY idx_coupon_commands_status_id (status, id)
);

CREATE TABLE order_events (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    event_id        CHAR(36)    NOT NULL,
    order_id        BIGINT      NOT NULL,
    user_id         BIGINT      NOT NULL,
    type            VARCHAR(40) NOT NULL,
    payload         TEXT        NOT NULL,
    status          VARCHAR(10) NOT NULL,
    attempts        INT         NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(6) NOT NULL,
    lease_token     VARCHAR(36) NULL,
    lease_until     DATETIME(6) NULL,
    created_at      DATETIME(6) NOT NULL,
    UNIQUE KEY uk_order_events_event_id (event_id),
    KEY idx_order_events_order_id_status_id (order_id, status, id),
    KEY idx_order_events_status_next_attempt_at (status, next_attempt_at),
    KEY idx_order_events_status_id (status, id),
    KEY idx_order_events_status_created_at (status, created_at)
);

-- 왜: 같은 상품의 사건은 상품 행 잠금 아래에서 기록되어 id 순서와 version 순서가 같고, UNIQUE가 같은 버전의 두 번 기록을 막습니다
CREATE TABLE product_events (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    event_id        CHAR(36)    NOT NULL,
    product_id      BIGINT      NOT NULL,
    version         BIGINT      NOT NULL,
    type            VARCHAR(30) NOT NULL,
    payload         TEXT        NOT NULL,
    status          VARCHAR(10) NOT NULL,
    attempts        INT         NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(6) NOT NULL,
    lease_token     VARCHAR(36) NULL,
    lease_until     DATETIME(6) NULL,
    created_at      DATETIME(6) NOT NULL,
    UNIQUE KEY uk_product_events_event_id (event_id),
    UNIQUE KEY uk_product_events_product_id_version (product_id, version),
    KEY idx_product_events_product_id_status_id (product_id, status, id),
    KEY idx_product_events_status_id (status, id)
);

CREATE TABLE reconciliation_runs (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    kind             VARCHAR(20)  NOT NULL,
    window_from      DATETIME(6)  NOT NULL,
    window_to        DATETIME(6)  NOT NULL,
    started_at       DATETIME(6)  NOT NULL,
    finished_at      DATETIME(6)  NULL,
    checked_count    INT          NULL,
    mismatched_count INT          NULL,
    summary          VARCHAR(500) NULL
);

CREATE TABLE reconciliation_items (
    id                BIGINT AUTO_INCREMENT PRIMARY KEY,
    run_id            BIGINT       NOT NULL,
    attempt_id        VARCHAR(64)  NOT NULL,
    issue             VARCHAR(30)  NOT NULL,
    internal_snapshot VARCHAR(500) NOT NULL,
    pg_snapshot       VARCHAR(500) NOT NULL,
    action            VARCHAR(200) NOT NULL,
    created_at        DATETIME(6)  NOT NULL
);

CREATE TABLE shedlock (
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMP(3) NOT NULL,
    locked_at  TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    locked_by  VARCHAR(255) NOT NULL
);
