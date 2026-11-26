-- 선착순 이벤트 쿠폰(로드맵 2단계): 응모는 Redis가 판정하고, 발급 소비자가 결과를 여기에 남깁니다.
ALTER TABLE coupon_templates ADD COLUMN first_come BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE first_come_entries (
    template_id    BIGINT      NOT NULL,
    user_id        BIGINT      NOT NULL,
    status         VARCHAR(10) NOT NULL, -- ISSUED / REJECTED(DB 한도 초과)
    user_coupon_id BIGINT      NULL,
    decided_at     DATETIME(6) NOT NULL,
    PRIMARY KEY (template_id, user_id)
);
