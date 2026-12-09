# 전시 데이터 모델

[← 데이터 모델 안내](../04-data.md)

`display_db`는 **어느 기획전에 어떤 상품을 언제, 어떤 순서로 보여줄지** 저장합니다. 한 지면에 여러 구좌를 배치하고, 구좌마다 상품 목록을 편성합니다. 상품명·가격·품절 정보는 조회용 카드를 조립할 때 order의 내부 API에서 가져옵니다.

## 기획전 지면과 구좌, 상품 편성

```mermaid
erDiagram
    exhibitions ||..o{ exhibition_sections : "exhibition_id"
    exhibition_sections ||..o{ exhibition_section_products : "section_id"

    exhibitions {
        bigint id PK
        varchar title
        varchar status
        datetime start_at
        datetime end_at
        bigint content_version
        bigint min_serve_version
        datetime created_at
        datetime updated_at
    }
    exhibition_sections {
        bigint id PK
        bigint exhibition_id
        varchar type
        varchar selection_type
        varchar title
        int sort_order
        varchar status
        datetime start_at
        datetime end_at
    }
    exhibition_section_products {
        bigint id PK
        bigint section_id
        bigint product_id
        int sort_order
    }
```

점선은 애플리케이션이 관리하는 논리 관계입니다. `exhibition_sections.exhibition_id`와 `exhibition_section_products.section_id`는 필수이며 SQL 조회에서 조인합니다. DDL에 외래 키는 없습니다. `exhibition_section_products.product_id`는 order의 `products.id`를 가리킵니다.

- **기획전 지면**(`exhibitions`, 코드의 `Exhibition`)에 제목, 게시 상태, 노출 기간을 저장합니다. 지면과 구좌의 상태는 `DRAFT`, `PUBLISHED`, `SUSPENDED`입니다. 각 행의 시작 시각은 종료 시각보다 앞서야 하고, 구좌의 노출 기간이 지면 안에 들어가는지는 애플리케이션이 별도로 검사합니다.
- **구좌**(`exhibition_sections`)는 지면 안에 배치하는 상품 목록 영역입니다. 구좌에는 `PRODUCT_LIST`와 상품을 직접 고르는 `MANUAL`만 지원합니다. 두 값은 DB 제약으로 확인합니다.
- **상품 편성**(`exhibition_section_products`)에는 어느 구좌에 어느 상품을 배치했는지 기록합니다. `(section_id, product_id)`에 묶음 유일 제약이 있어 같은 구좌에서 같은 상품을 중복 편성할 수 없습니다. 한 기획전의 서로 다른 구좌에 같은 상품을 담을 수 있습니다. 구좌의 `sort_order`가 같으면 DB ID 순으로 보여 줍니다.

지면을 수정할 때는 지면 버전을 확인한 뒤 구좌와 상품 편성을 한 트랜잭션에서 교체합니다. 하위 행의 내부 PK는 교체 시 다시 만들어집니다. 초안 삭제도 지면과 하위 행을 같은 트랜잭션에서 삭제합니다. [초기 DDL](../../../services/display/infra/src/main/resources/db/migration/V1__init.sql) · [편집 저장 어댑터](../../../services/display/infra/src/main/kotlin/com/commerce/display/exhibition/infra/persistence/ExhibitionPersistenceAdapter.kt) · [구좌·상품 조인](../../../services/display/infra/src/main/kotlin/com/commerce/display/exhibition/infra/persistence/repository/ExhibitionQueryRepository.kt)

## 편집 버전과 노출 가능한 카드

`content_version`은 운영자가 읽은 지면 버전과 저장 시점의 버전이 같은지 확인하는 데 사용합니다. `min_serve_version`은 고객에게 제공할 수 있는 카드의 **최소 내용 버전**입니다. 예를 들어 버전 3에서 상품을 빼 버전 4로 저장하면 내부 최소 버전도 4가 되어, 애플리케이션은 버전 3 카드의 노출을 막습니다. 지면의 현재 게시 상태와 기간도 확인합니다.

카드는 Valkey의 `display:exhibition:v1:<지면 ID>`에 해시로 보관합니다. 내용 버전, 조립 기준 시각, 백그라운드 갱신 기준 시각과 조립한 본문을 담습니다. 지면과 구좌는 MySQL에서, 상품 카드는 order에서 읽어 다시 조립할 수 있습니다. 카드의 허용 나이와 Valkey 보관 만료는 각각 설정합니다. [수정 흐름](../../../services/display/core/src/main/kotlin/com/commerce/display/exhibition/application/ReplaceExhibitionService.kt) · [카드 제공 판단](../../../services/display/core/src/main/kotlin/com/commerce/display/viewing/application/GetExhibitionService.kt) · [Valkey 저장 형식](../../../services/display/infra/src/main/kotlin/com/commerce/display/viewing/infra/redis/RedisExhibitionSnapshotStore.kt) · [전시 설정](../../../services/display/boot/src/main/resources/application.yml)

## 용어와 구조 검토

- 설명에서는 **기획전 지면 → 구좌 → 상품 편성**으로 읽으면 테이블의 역할이 분명해집니다. `ITEM`은 여기서 주문 품목이나 상품 원본과 다른 개념입니다.
- 구좌를 자체 기능이나 다른 API에서 계속 참조해야 할 때는 ID를 보존하는 부분 수정이 필요합니다. 현재 편집은 지면 전체를 교체하므로 안정적인 식별자는 지면 ID까지만 필요합니다.
- 기획전 행의 `page_type`은 `EXHIBITION`만 가능해 제거했습니다. 구좌의 `type`과 `selection_type`은 관리자 API에 있는 필드이며 각각 허용되는 값이 하나입니다. [편집 규칙](../../../services/display/core/src/main/kotlin/com/commerce/display/exhibition/domain/ExhibitionRules.kt)
