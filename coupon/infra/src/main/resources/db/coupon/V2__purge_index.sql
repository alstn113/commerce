-- 명령 기록 정리(끝난 지 오래된 사용 건 찾기)가 표 전체를 훑지 않게.
ALTER TABLE coupon_usages ADD KEY ix_status_updated (status, updated_at);
