-- DB 기준선 검색과 검색 장애 시 폴백용 FULLTEXT(ngram). 첫 FULLTEXT 추가는 테이블을 다시 만들므로 컬럼 변경과 따로 둡니다.
ALTER TABLE products ADD FULLTEXT KEY ft_name (name) WITH PARSER ngram;
