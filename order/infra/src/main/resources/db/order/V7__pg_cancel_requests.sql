-- 토스 취소 요청 기록. 토스를 부르기 "전에" 별도 트랜잭션으로 커밋합니다(Airbnb Orpheus: 키를 호출 전에 저장).
-- 다시 보낼 때는 여기 저장된 금액·사유를 그대로 씁니다(토스는 본문을 "같은 요청" 판단에 넣지 않으므로 본문 고정).
-- 토스 멱등키는 15일 유효: 첫 전송 뒤 14일이 지나면 다시 보내지 않고 사람이 대사로 확인합니다.
CREATE TABLE pg_cancel_requests (
    idempotency_key VARCHAR(100) PRIMARY KEY,  -- cancel:{unitId} / void:{attemptId}
    attempt_id      VARCHAR(64)  NOT NULL,
    payment_key     VARCHAR(200) NOT NULL,
    amount          BIGINT       NOT NULL,
    reason          VARCHAR(200) NOT NULL,
    first_sent_at   DATETIME(6)  NOT NULL,
    completed_at    DATETIME(6)  NULL,
    KEY ix_attempt (attempt_id)
);
