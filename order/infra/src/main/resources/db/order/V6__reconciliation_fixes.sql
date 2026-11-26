-- V5 이전에 승인된 결제는 approved_at이 비어 있어, 대사가 "우리는 승인 안 함 + 이미 포기"로 보고 망취소할 수 있었습니다(리뷰 발견).
-- 승인을 기록했던 시도를 모두 채웁니다: APPROVED·CANCELED, 그리고 확정 거절로 RELEASING·CLOSED가 된 결제 완료 주문의 시도.
UPDATE payment_attempts SET approved_at = updated_at WHERE approved_at IS NULL AND status IN ('APPROVED', 'CANCELED');
UPDATE payment_attempts a JOIN orders o ON o.active_attempt_id = a.id
   SET a.approved_at = a.updated_at
 WHERE a.approved_at IS NULL AND o.status IN ('PAID', 'HOLD', 'CANCELED');

-- 대사 장부 쿼리(취소 누계·순매출)가 시도 ID로 주문을 찾습니다.
ALTER TABLE orders ADD KEY ix_active_attempt (active_attempt_id);
