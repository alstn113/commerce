ALTER TABLE expired_order_payment_recoveries
    ADD COLUMN missing_checks INT NOT NULL DEFAULT 0;
