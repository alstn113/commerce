-- 검색 측정용 상품 시드(order_db.products + 상품마다 기본 SKU 하나 order_db.skus). 기본 500,000건, 한글 상품명 {브랜드} {명사} {수식어} {순번}.
-- 실행: docker exec -i commerce-k6-mysql mysql -uroot -proot order_db < tests/load/search/seed-products.sql
--       건수 조절: (echo "SET @seed_rows = 2000;"; cat tests/load/search/seed-products.sql) | docker exec -i commerce-k6-mysql mysql -uroot -proot order_db
-- 분포 [가정]: 판매중 60%(그중 재고 0이 10%)·판매중지 30%·삭제 10%, 카테고리 cat-001~cat-200, 가격은 1천원~약 3천만원 로그 분포.
--   명사는 POW(RAND(), 2)로 쏠리게 뽑아 흔한 낱말(노트북 약 16%)·중간(우산 약 1%)·드문 낱말(아래 5개, 각 약 0.004%)·없는 낱말 네 부류를 만듭니다.
-- 시드는 사건을 만들지 않으므로 끝난 뒤 catalog 전체 재색인이 필요합니다(catalog.indexing.scheduled-reindex-enabled=true).
SET @seed_rows = IFNULL(@seed_rows, 500000);
SET SESSION cte_max_recursion_depth = 1000000;
ALTER TABLE products DROP INDEX ft_products_name;
-- 두 INSERT는 한 트랜잭션입니다(DDL은 암묵적 커밋이라 트랜잭션 밖). SKU는 이번 실행이 만든 상품(id >= @first_product_id)에만 넣어 다시 실행해도 기존 상품의 기본 SKU와 부딪히지 않습니다.
START TRANSACTION;
SET @first_product_id = (SELECT IFNULL(MAX(id), 0) + 1 FROM products);
INSERT INTO products (name, representative_amount, category, status, version)
WITH RECURSIVE seq (n) AS (
    SELECT 1
    UNION ALL
    SELECT n + 1 FROM seq WHERE n < @seed_rows
),
draw AS (
    SELECT n, RAND() AS status_roll, RAND() AS rare_roll FROM seq
)
SELECT /*+ NO_MERGE(draw) */
    CONCAT(
        ELT(1 + n % 20, '삼성', '엘지', '한솔', '대림', '다온', '새봄', '하늘', '모아', '나래', '푸른',
            '우리', '한빛', '소담', '가온', '누리', '다솜', '마루', '보람', '세움', '이든'),
        ' ',
        ELT(1 + FLOOR(POW(RAND(), 2) * 40), '노트북', '스마트워치', '무선이어폰', '키보드', '마우스', '모니터',
            '티셔츠', '청바지', '운동화', '백팩', '텀블러', '선풍기', '가습기', '청소기', '공기청정기', '전기포트',
            '에어프라이어', '블렌더', '헤어드라이어', '면도기', '캠핑의자', '텐트', '자전거', '헬멧', '요가매트',
            '덤벨', '폼롤러', '샴푸', '린스', '바디워시', '선크림', '립밤', '마스크팩', '원피스', '후드티', '니트',
            '양말', '목도리', '장갑', '우산'),
        ' ',
        ELT(1 + FLOOR(RAND() * 15), '프리미엄', '슬림', '프로', '라이트', '미니', '맥스', '에코', '클래식',
            '스페셜', '베이직', '울트라', '컴팩트', '플러스', '에디션', '오리지널'),
        IF(rare_roll < 0.0002, CONCAT(' ', ELT(1 + FLOOR(RAND() * 5), '아르페지오', '칼림바', '우쿨렐레', '하모니카', '오카리나')), ''),
        ' ',
        n
    ),
    1000 * ROUND(POW(10, 0.5 + RAND() * 3.5)),
    CONCAT('cat-', LPAD(1 + (n * 7 + FLOOR(POW(RAND(), 3) * 200)) % 200, 3, '0')),
    CASE WHEN status_roll < 0.6 THEN 'ON_SALE' WHEN status_roll < 0.9 THEN 'SUSPENDED' ELSE 'DELETED' END,
    1
FROM draw;
-- 상품마다 옵션 없는 기본 SKU 하나: 판매중이면 10%가 재고 0, 나머지는 1~100. 판매중지·삭제 상품의 SKU는 상품 상태를 복제한다.
INSERT INTO skus (product_id, price_amount, available_quantity, status, product_status)
SELECT id, representative_amount, IF(RAND() < 0.1, 0, 1 + FLOOR(RAND() * 100)), 'ON_SALE', status FROM products WHERE id >= @first_product_id;
COMMIT;
ALTER TABLE products ADD FULLTEXT KEY ft_products_name (name) WITH PARSER ngram;
SELECT COUNT(*) AS products, SUM(status = 'ON_SALE') AS on_sale, COUNT(DISTINCT category) AS categories, (SELECT COUNT(*) FROM skus) AS skus,
    (SELECT COUNT(*) FROM products p WHERE NOT EXISTS (SELECT 1 FROM skus s WHERE s.product_id = p.id)) AS products_without_sku FROM products;
