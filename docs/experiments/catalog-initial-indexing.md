# 첫 색인 중 가격 변경의 검색 반영을 검증

보고서 10편의 재현 기록입니다. 실행일은 2026-12-11(KST), 기준 커밋은 `7b6cd7b2`입니다.

## 재현 조건

OpenSearch 검색 별칭이 없는 상태로 상품 원본의 가격을 25,000원으로 준비하고 Kafka에 버전 4의 20,000원 변경 메시지를 보냅니다. 초기 적재 후 가격 상한을 22,000원으로 넣어 검색합니다. 별도 시험은 두 번째 페이지 적재 실패와 재실행을 확인합니다.

## 실행

JDK 25와 Docker를 준비한 뒤 이 브랜치의 저장소 루트에서 실행합니다.

```sh
./gradlew --no-daemon --build-cache --max-workers=1 \
  :services:catalog:boot:integrationTest --tests '*BootstrapReindexIT' \
  :tests:system:e2eTest --tests '*CatalogSearchEndToEndTest'
```

Gradle 결과 XML은 각 모듈의 `build/test-results/<작업 이름>/`에 생성됩니다.

## 결과

별칭 연결 뒤 해당 상품은 20,000원으로 검색되고 응답의 검색 출처는 `SEARCH`입니다. 원본 서비스의 검색 폴백 호출은 없습니다. 적재가 중간에 실패하면 별칭을 열지 않고, 재실행하면 처음부터 읽습니다.

- `BootstrapReindexIT` 4건 통과.
- `CatalogSearchEndToEndTest` 2건 통과.

## 범위

상품 소량의 초기 적재와 변경 이벤트 반영을 확인합니다. 검색 가시성의 지연 분포나 운영 규모의 색인 속도는 측정하지 않습니다.

## 추가 검증 코드

- [BootstrapReindexIT.kt](../../services/catalog/boot/src/integrationTest/kotlin/com/commerce/catalog/indexing/application/BootstrapReindexIT.kt)
