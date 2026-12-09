# 검색 색인과 인기 순위, 요청 제한 상태

[← 데이터 모델 안내](../04-data.md)

catalog와 gateway는 자체 MySQL 스키마가 없습니다. catalog는 order가 소유한 상품과 거래를 검색 색인과 인기 순위로 가공합니다. gateway는 요청 제한에 필요한 상태만 Valkey에 보관합니다.

```mermaid
flowchart LR
    source["order MySQL<br/>상품, 결제, 취소"]
    order["order 서비스"]
    events["Kafka"]
    indexer["catalog<br/>색인 컨슈머"]
    ranking["catalog<br/>랭킹 컨슈머"]
    search["OpenSearch<br/>상품 검색 색인"]
    rank["Valkey<br/>판매량 집계와 순위표"]
    source -->|원본과 아웃박스| order
    order -->|상품과 주문 이벤트 발행| events
    events -->|상품 이벤트| indexer
    events -->|결제와 취소 이벤트| ranking
    indexer --> search
    ranking --> rank
```

재색인과 랭킹 재집계는 catalog가 order의 내부 HTTP API에서 데이터를 읽어 각각 OpenSearch와 Valkey에 다시 저장합니다.

## catalog 검색 색인

- **문서 식별자와 필드.** 문서 ID는 order의 `products.id`를 문자열로 변환한 값입니다. 문서에는 `productId`, `name`, `category`, `price`, `status`, `version`, `occurredAt`, `indexedAt`을 저장합니다. `price`는 상품 대표가이고 구매 옵션별 SKU 단가는 order가 관리합니다.
- **색인 세대와 상품 버전.** `products-v<N>`의 `N`은 물리 인덱스를 교체할 때 쓰는 세대 번호입니다. 문서의 `version`은 상품 변경 순서를 나타냅니다. OpenSearch는 그 값을 외부 버전으로 받아 예전 상품 변경의 덮어쓰기를 막습니다.
- **검색 대상과 복구.** `products`는 쓰기 별칭이며, `products-visible`은 `ON_SALE` 문서만 읽는 검색 별칭입니다. 삭제 문서도 `DELETED`와 버전을 남기고, 재색인 중에는 `products-reindex-target`으로 만들고 있는 인덱스를 가리킵니다. 검색 후보의 판매 상태와 가격은 order 내부 API에서 재확인하며, 확인할 수 없으면 색인에 남은 값과 함께 미확인 상태를 응답합니다.

[OpenSearch 매핑](../../../services/catalog/infra/src/main/resources/opensearch/products-mappings.json) · [색인 이름과 별칭](../../../services/catalog/infra/src/main/kotlin/com/commerce/catalog/common/infra/opensearch/ProductIndexNames.kt) · [색인 쓰기 어댑터](../../../services/catalog/infra/src/main/kotlin/com/commerce/catalog/indexing/infra/opensearch/OpenSearchProductIndexAdapter.kt) · [검색 결과 확인](../../../services/catalog/core/src/main/kotlin/com/commerce/catalog/search/application/SearchProductsService.kt)

## catalog 인기 순위

- **판매량 집계.** `catalog:ranking:{popular}:bucket:<시간 번호>`는 시간 구간마다 상품 ID를 멤버로, 판매 수량을 점수로 보관하는 정렬 집합(ZSET)입니다. `applied:<eventId>`는 같은 Kafka 이벤트의 재전달을 가려내는 데 씁니다. 기본 집계 범위는 1시간 단위 24개 구간입니다.
- **조회용 순위표.** 워커는 집계에서 후보를 뽑고 order에서 상품 상태를 확인한 뒤 `snapshot:v1`에 순위표를 저장합니다. API는 이 스냅샷을 읽습니다.
- **재집계.** 순위 원본을 다시 만들 때 order의 판매 집계 API 결과를 `tmp:<runId>:<시간 번호>`에 적재합니다. `lock:rebuild`, `rebuilding`, `meta`는 작업 선점, 현재 재집계, 준비 시점을 기록합니다. 스냅샷 갱신이나 재색인 스케줄러의 ShedLock도 catalog의 Valkey를 사용합니다.

[랭킹 키 정의](../../../services/catalog/infra/src/main/kotlin/com/commerce/catalog/ranking/infra/redis/RankingKeys.kt) · [이벤트 반영 스크립트](../../../services/catalog/infra/src/main/resources/lua/catalog/ranking/apply.lua) · [판매 집계 재구축](../../../services/catalog/core/src/main/kotlin/com/commerce/catalog/ranking/application/RebuildRankingService.kt) · [순위표 갱신](../../../services/catalog/core/src/main/kotlin/com/commerce/catalog/ranking/application/RefreshPopularSnapshotService.kt) · [랭킹 설정](../../../services/catalog/boot/src/main/resources/application.yml)

## gateway 요청 제한

요청 제한 필터가 붙은 라우트에서 **접속 주소를 기준으로** 토큰 버킷을 사용합니다. 예를 들어 `order-write`는 지정된 주문·주문서·장바구니 쓰기 요청에 제한을 적용합니다. 접속 주소를 구하는 규칙과 버킷 설정은 gateway가 갖고, 토큰 버킷의 상태와 키 형식은 Spring Cloud Gateway의 Redis 연동이 관리합니다. Valkey에 닿지 않을 때 요청 제한에 막히지 않는 동작은 통합 테스트로 확인합니다.

[라우트와 버킷 설정](../../../services/gateway/boot/src/main/resources/application.yml) · [접속 주소 판정](../../../services/gateway/boot/src/main/kotlin/com/commerce/gateway/config/GatewayConfig.kt) · [요청 제한 통합 테스트](../../../services/gateway/boot/src/integrationTest/kotlin/com/commerce/gateway/GatewayApiTest.kt)

## 용어와 구조 검토

- 검색 문서의 `price`는 **상품 대표가**, 랭킹의 `score`는 **판매 수량 집계값**입니다. 구매를 확정할 SKU 단가와 구매 가능 수량은 order에 있습니다.
- 인기 순위의 **판매량 집계**, 고객에게 주는 **순위표**, 스케줄러나 재집계의 **작업 선점 상태**는 용도가 다릅니다. 특히 집계 노드의 키가 임의로 사라지면 순위가 달라질 수 있습니다. 앱은 단일 노드 접속만 지원하고 기본 설정에서 `noeviction`을 확인합니다. 재집계 중 같은 거래가 DB 집계와 Kafka 변경분에 모두 포함되는지 판단하려면 거래 기준 시점과 이벤트 식별자까지 대조해야 합니다. `applied:<eventId>`는 Kafka 재전달 중복을 가려내는 키입니다. [랭킹 저장소 기동 검사](../../../services/catalog/infra/src/main/kotlin/com/commerce/catalog/ranking/infra/redis/RankingRedisGuard.kt) · [재집계 교체 스크립트](../../../services/catalog/infra/src/main/resources/lua/catalog/ranking/rebuild-publish.lua)
- gateway 제한은 접속 주소 기준이므로 여러 주소에서 같은 SKU에 들어오는 전체 요청을 한데 묶는 장치와는 역할이 다릅니다. 로컬은 gateway와 쿠폰의 Valkey 인스턴스를 공유하고 카탈로그 랭킹과 전시에는 각각 별도 인스턴스를 둡니다. [로컬 Compose 설정](../../../infra/demo/compose.yaml)
