-- DB 기준선 검색 측정(50만 건 시드). 쿼리를 서버 안에서 반복 실행해 실행 시간(마이크로초)을 모읍니다. 네트워크·앱 구간은 빠집니다.
-- 실행: docker exec -i <mysql 컨테이너> mysql -uroot -proot --default-character-set=utf8mb4 order_db < tests/load/search/db-baseline.sql
--       반복 수 조절: (echo "SET @repetitions = 100;"; cat tests/load/search/db-baseline.sql) | docker exec -i ... mysql ...
-- FULLTEXT·카테고리 필터 질의 모양은 order의 ProductQueryRepository와 같습니다. LIKE는 order 내부 API에서 뺀 비교 기준선이라 이 파일에만 남습니다. 행을 클라이언트로 보내지 않고 세기만 합니다.
-- 재고 조건은 판매중 SKU의 최대 재고가 0보다 큰지(상품마다 SKU의 UK 앞 컬럼으로 찾는 집계 스칼라 비교, EXISTS는 SKU를 바깥으로 도는 세미조인으로 풀림)이고, 가격은 대표가(representative_amount)입니다.
-- 낱말 부류: common=상위 낱말(합쳐 약 35%), mid=약 1.3%, rare=약 0.004%, absent=0건.
SET @repetitions = IFNULL(@repetitions, 250);
ANALYZE TABLE products;
ANALYZE TABLE skus;
DROP TABLE IF EXISTS bench_result;
CREATE TABLE bench_result (
    kind          VARCHAR(16) NOT NULL,
    keyword_class VARCHAR(16) NOT NULL,
    micros        BIGINT      NOT NULL
);
DROP PROCEDURE IF EXISTS run_bench;
DELIMITER //
CREATE PROCEDURE run_bench(
    IN kind_name VARCHAR(16),
    IN class_name VARCHAR(16),
    IN statement_text TEXT,
    IN keywords TEXT,
    IN runs INT
)
BEGIN
    DECLARE counter INT DEFAULT 0;
    DECLARE keyword_count INT;
    DECLARE started DATETIME(6);
    SET keyword_count = 1 + LENGTH(keywords) - LENGTH(REPLACE(keywords, ',', ''));
    SET @bench_statement_text = statement_text;
    PREPARE bench_statement FROM @bench_statement_text;
    WHILE counter < runs DO
        SET @bench_keyword = SUBSTRING_INDEX(SUBSTRING_INDEX(keywords, ',', 1 + MOD(counter, keyword_count)), ',', -1);
        SET started = SYSDATE(6);
        EXECUTE bench_statement USING @bench_keyword;
        INSERT INTO bench_result VALUES (kind_name, class_name, TIMESTAMPDIFF(MICROSECOND, started, SYSDATE(6)));
        SET counter = counter + 1;
    END WHILE;
    DEALLOCATE PREPARE bench_statement;
END//
DELIMITER ;

SET @sellable = '(SELECT MAX(skus.available_quantity) FROM skus WHERE skus.product_id = products.id AND skus.status = ''ON_SALE'') > 0';
SET @page = 'SELECT COUNT(*) INTO @bench_rows FROM (SELECT id, name, category, representative_amount, status, version FROM products WHERE ';
SET @tail = ' ORDER BY id DESC LIMIT 20) AS page';
SET @like_sql = CONCAT(@page, 'status = ''ON_SALE'' AND ', @sellable, ' AND name LIKE CONCAT(''%'', ?, ''%'')', @tail);
SET @fulltext_sql = CONCAT(@page,
    'MATCH(name) AGAINST (CONCAT(''"'', ?, ''"'') IN BOOLEAN MODE) AND status = ''ON_SALE'' AND ', @sellable, @tail);
SET @prefix_sql = CONCAT(@page, 'status = ''ON_SALE'' AND ', @sellable, ' AND name LIKE CONCAT(?, ''%'')', @tail);
SET @category_sql = CONCAT(@page,
    'status = ''ON_SALE'' AND category = ? AND representative_amount BETWEEN 50000 AND 500000 AND ', @sellable, @tail);

SET @common = '노트북,스마트워치,무선이어폰,키보드,마우스';
SET @mid = '우산,장갑,목도리,양말,니트';
SET @rare = '칼림바,아르페지오,우쿨렐레,하모니카,오카리나';
SET @absent = '존재하지않는낱말,없는상품이름,미등록브랜드';
SET @brands = '삼성,엘지,한솔,대림,다온,새봄,하늘,모아,나래,푸른';
SET @rare_prefixes = '삼성 칼림바,엘지 우쿨렐레,한솔 하모니카,대림 오카리나,다온 아르페지오';
SET @categories = 'cat-001,cat-017,cat-050,cat-101,cat-150,cat-200,cat-033,cat-077';

CALL run_bench('like', 'common', @like_sql, @common, 10);
CALL run_bench('fulltext', 'common', @fulltext_sql, @common, 10);
CALL run_bench('prefix', 'common', @prefix_sql, @brands, 10);
CALL run_bench('category_price', 'common', @category_sql, @categories, 10);
DELETE FROM bench_result;

CALL run_bench('like', 'common', @like_sql, @common, @repetitions);
CALL run_bench('like', 'mid', @like_sql, @mid, @repetitions);
CALL run_bench('like', 'rare', @like_sql, @rare, @repetitions);
CALL run_bench('like', 'absent', @like_sql, @absent, @repetitions);
CALL run_bench('fulltext', 'common', @fulltext_sql, @common, @repetitions);
CALL run_bench('fulltext', 'mid', @fulltext_sql, @mid, @repetitions);
CALL run_bench('fulltext', 'rare', @fulltext_sql, @rare, @repetitions);
CALL run_bench('fulltext', 'absent', @fulltext_sql, @absent, @repetitions);
CALL run_bench('prefix', 'common', @prefix_sql, @brands, @repetitions);
CALL run_bench('prefix', 'rare', @prefix_sql, @rare_prefixes, @repetitions);
CALL run_bench('prefix', 'absent', @prefix_sql, @absent, @repetitions);
CALL run_bench('category_price', 'common', @category_sql, @categories, @repetitions);

WITH ranked AS (
    SELECT
        kind,
        keyword_class,
        micros,
        ROW_NUMBER() OVER (PARTITION BY kind, keyword_class ORDER BY micros) AS position,
        COUNT(*) OVER (PARTITION BY kind, keyword_class) AS runs
    FROM bench_result
)
SELECT
    kind,
    keyword_class,
    MAX(runs) AS runs,
    ROUND(MAX(IF(position <= CEIL(runs * 0.50), micros, NULL)) / 1000, 2) AS p50_ms,
    ROUND(MAX(IF(position <= CEIL(runs * 0.95), micros, NULL)) / 1000, 2) AS p95_ms,
    ROUND(MAX(IF(position <= CEIL(runs * 0.99), micros, NULL)) / 1000, 2) AS p99_ms,
    ROUND(MAX(micros) / 1000, 2) AS max_ms
FROM ranked
GROUP BY kind, keyword_class
ORDER BY FIELD(kind, 'like', 'fulltext', 'prefix', 'category_price'), FIELD(keyword_class, 'common', 'mid', 'rare', 'absent');

SELECT 'rows_found_common_like' AS label, COUNT(*) AS value
FROM (SELECT id FROM products WHERE status = 'ON_SALE' AND (SELECT MAX(skus.available_quantity) FROM skus WHERE skus.product_id = products.id AND skus.status = 'ON_SALE') > 0 AND name LIKE '%노트북%') AS matched;
SELECT 'rows_found_rare_like' AS label, COUNT(*) AS value
FROM (SELECT id FROM products WHERE status = 'ON_SALE' AND (SELECT MAX(skus.available_quantity) FROM skus WHERE skus.product_id = products.id AND skus.status = 'ON_SALE') > 0 AND name LIKE '%칼림바%') AS matched;

EXPLAIN ANALYZE SELECT id, name, category, representative_amount, status, version FROM products
WHERE status = 'ON_SALE' AND (SELECT MAX(skus.available_quantity) FROM skus WHERE skus.product_id = products.id AND skus.status = 'ON_SALE') > 0 AND name LIKE '%노트북%' ORDER BY id DESC LIMIT 20;
EXPLAIN ANALYZE SELECT id, name, category, representative_amount, status, version FROM products
WHERE status = 'ON_SALE' AND (SELECT MAX(skus.available_quantity) FROM skus WHERE skus.product_id = products.id AND skus.status = 'ON_SALE') > 0 AND name LIKE '%존재하지않는낱말%' ORDER BY id DESC LIMIT 20;
EXPLAIN ANALYZE SELECT id, name, category, representative_amount, status, version FROM products
WHERE MATCH(name) AGAINST ('"노트북"' IN BOOLEAN MODE) AND status = 'ON_SALE' AND (SELECT MAX(skus.available_quantity) FROM skus WHERE skus.product_id = products.id AND skus.status = 'ON_SALE') > 0 ORDER BY id DESC LIMIT 20;
EXPLAIN ANALYZE SELECT id, name, category, representative_amount, status, version FROM products
WHERE status = 'ON_SALE' AND (SELECT MAX(skus.available_quantity) FROM skus WHERE skus.product_id = products.id AND skus.status = 'ON_SALE') > 0 AND name LIKE '삼성%' ORDER BY id DESC LIMIT 20;
EXPLAIN ANALYZE SELECT id, name, category, representative_amount, status, version FROM products
WHERE status = 'ON_SALE' AND category = 'cat-017' AND representative_amount BETWEEN 50000 AND 500000 AND (SELECT MAX(skus.available_quantity) FROM skus WHERE skus.product_id = products.id AND skus.status = 'ON_SALE') > 0
ORDER BY id DESC LIMIT 20;
DROP PROCEDURE run_bench;
DROP TABLE bench_result;
