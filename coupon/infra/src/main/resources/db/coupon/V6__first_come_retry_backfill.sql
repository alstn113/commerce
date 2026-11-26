-- V5 이전에 접수된 ACCEPTED는 다음 시도 시각이 비어 재발행에서 빠짐 → 접수 1분 뒤로 채움(리뷰 81).
UPDATE first_come_entries SET next_attempt_at = DATE_ADD(accepted_at, INTERVAL 1 MINUTE) WHERE status = 'ACCEPTED' AND next_attempt_at IS NULL AND accepted_at IS NOT NULL;
