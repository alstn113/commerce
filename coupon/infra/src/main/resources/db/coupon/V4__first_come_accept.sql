-- 선착순: 당첨 접수를 202 전에 DB에 남김(Redis 장애 조치로 당첨 기록을 잃어도 재발행), 이벤트를 DB 기준으로 다시 열 수 있게 생성 시각.
ALTER TABLE first_come_entries MODIFY decided_at DATETIME(6) NULL, ADD COLUMN accepted_at DATETIME(6) NULL, ADD KEY ix_status_accepted (status, accepted_at);
ALTER TABLE coupon_templates ADD COLUMN created_at DATETIME(6) NULL;
