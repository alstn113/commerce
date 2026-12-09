CREATE TABLE inbox (
    event_id    VARCHAR(36) PRIMARY KEY,
    order_id    BIGINT      NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    received_at DATETIME(6) NOT NULL,
    KEY idx_inbox_received_at (received_at)
);

CREATE TABLE notifications (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    event_id            VARCHAR(36)  NOT NULL,
    user_id             BIGINT       NOT NULL,
    order_id            BIGINT       NOT NULL,
    event_type          VARCHAR(40)  NOT NULL,
    message             VARCHAR(500) NOT NULL,
    occurred_at         DATETIME(6)  NOT NULL,
    created_at          DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    status              VARCHAR(10)  NOT NULL,
    attempts            INT          NOT NULL DEFAULT 0,
    next_attempt_at     DATETIME(6)  NOT NULL,
    lease_token         VARCHAR(36)  NULL,
    lease_until         DATETIME(6)  NULL,
    provider_accepted_at DATETIME(6)  NULL,
    provider_message_id VARCHAR(255) NULL,
    last_error          VARCHAR(200) NULL,
    UNIQUE KEY uk_notifications_event_id (event_id),
    KEY idx_notifications_status_next_attempt_at (status, next_attempt_at),
    KEY idx_notifications_status_id (status, id),
    KEY idx_notifications_user_id (user_id),
    KEY idx_notifications_status_lease_until (status, lease_until)
);

CREATE TABLE shedlock (
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMP(3) NOT NULL,
    locked_at  TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    locked_by  VARCHAR(255) NOT NULL
);
