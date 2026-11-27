-- 상품 원본의 검색·노출 대상 필드. 기존 행은 기본값(판매중, 버전 1)을 받고 사건이 없으므로 첫 배포 뒤 전체 재색인이 필요합니다.
-- version은 이름·카테고리·가격·상태가 바뀔 때만 UPDATE 한 문장 안에서 1씩 올립니다(재고 변경은 올리지 않음).
ALTER TABLE products
    ADD COLUMN category   VARCHAR(40) NOT NULL DEFAULT 'uncategorized',
    ADD COLUMN status     VARCHAR(10) NOT NULL DEFAULT 'ON_SALE', -- ON_SALE / SUSPENDED / DELETED
    ADD COLUMN version    BIGINT      NOT NULL DEFAULT 1,
    ADD COLUMN updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    ADD KEY ix_status_id (status, id),
    ADD KEY ix_status_category_id (status, category, id);
