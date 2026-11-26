-- 발송 직전 "같은 주문에 더 새 알림이 있나"를 표 전체를 훑지 않고 보려고.
ALTER TABLE notifications ADD KEY ix_order_id (order_id, id);
