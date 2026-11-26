-- 정리 작업(오래된 수신함 지우기)이 표 전체를 훑지 않게. 끝난 알림은 ix_pending(status, next_attempt_at)을 씁니다.
ALTER TABLE inbox ADD KEY ix_received (received_at);
