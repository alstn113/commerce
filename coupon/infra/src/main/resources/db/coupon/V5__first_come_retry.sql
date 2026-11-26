-- 재발행 백오프: 오래 결과가 없는 몇 건이 계속 앞을 막지 않게 건마다 다음 시도 시각과 횟수.
ALTER TABLE first_come_entries ADD COLUMN republish_count INT NOT NULL DEFAULT 0, ADD COLUMN next_attempt_at DATETIME(6) NULL,
  ADD KEY ix_status_next (status, next_attempt_at);
