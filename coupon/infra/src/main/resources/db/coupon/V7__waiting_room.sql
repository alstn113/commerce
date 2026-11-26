-- 대기열(로드맵 3단계): 선착순 이벤트마다 입장 제한을 쓸지.
ALTER TABLE coupon_templates ADD COLUMN waiting_room BOOLEAN NOT NULL DEFAULT FALSE;
