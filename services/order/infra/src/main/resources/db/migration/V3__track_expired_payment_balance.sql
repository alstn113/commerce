ALTER TABLE expired_order_payment_recoveries
    ADD COLUMN observed_balance BIGINT NULL,
    ADD COLUMN balance_checked_at DATETIME(6) NULL;
