# 주문 데이터 모델

[데이터 소유권](../04-data.md) · [주문과 결제 흐름](../03-runtime.md)

`order_db`가 상품과 SKU, 장바구니, 주문서, 주문, 결제 시도의 원본을 관리합니다. 예를 들어 운동화 한 상품에 260mm와 270mm SKU가 있다면 각 SKU가 자기 재고와 판매 단가를 가집니다. 장바구니의 260mm 두 개를 결제하면 주문에는 품목 한 줄과 수량 행 두 개가 생깁니다.

그림의 점선은 ID를 통한 논리 관계입니다. 주문 DB에는 물리적 외래 키가 없습니다. 주요 컬럼과 제약만 표시했으며 `PK`와 `UK`는 실제 기본 키와 단일 컬럼 유일 키입니다. 복합 유일 키는 그림 아래에 적었습니다. 전체 스키마는 [Flyway 마이그레이션](../../../services/order/infra/src/main/resources/db/migration/)에서 확인할 수 있습니다.

## 상품, 판매 재고와 장바구니

```mermaid
erDiagram
    products ||..o{ skus : product_id
    carts ||..o{ cart_items : user_id
    skus ||..o{ cart_items : sku_id

    products {
        bigint id PK
        bigint representative_amount
        varchar status
        bigint version
    }
    skus {
        bigint id PK
        bigint product_id
        varchar first_option_value
        varchar second_option_value
        bigint price_amount
        bigint available_quantity
        varchar status
        varchar product_status
    }
    carts {
        bigint user_id PK
    }
    cart_items {
        bigint user_id PK
        bigint sku_id PK
        int quantity
    }
```

- `skus.available_quantity`은 **지금 새 주문에 쓸 수 있는 수량**입니다. 결제하기에서 SKU를 잠그고 가격·판매 상태를 확인한 뒤 조건부 `UPDATE`로 차감합니다. 여러 SKU를 담아도 주문과 모든 차감은 함께 커밋됩니다. 승인 성공 때 이미 확보한 수량으로 주문을 확정하고, 미결제 만료나 취소 때 해당 SKU에 수량을 돌려줍니다. 재고의 음수 저장은 DB 검사 제약이 막습니다. [재고 차감 코드](../../../services/order/infra/src/main/kotlin/com/commerce/order/product/infra/persistence/repository/SkuQueryRepository.kt)
- 같은 상품에서는 `(product_id, first_option_value, second_option_value)`가 유일합니다. `skus.product_status`에는 상품 상태를 복제해 SKU를 차감할 때 판매 가능 여부를 함께 검사합니다.
- `products.representative_amount`는 상품 목록과 검색에 쓰는 대표가입니다. 판매 중인 SKU 중 최저가를 쓰고, 판매 중인 SKU가 없으면 삭제되지 않은 SKU 중 최저가를 씁니다. SKU 재고 수량은 대표가 계산에 쓰이지 않습니다. [대표가 정책](../../../services/order/core/src/main/kotlin/com/commerce/order/product/domain/service/RepresentativePricePolicy.kt)
- `carts`는 사용자당 한 행으로, 장바구니의 수량·줄 수 한도를 검사하는 쓰기와 같은 고객의 주문 생성을 직렬화하는 데 씁니다. 실제 담은 품목과 수량은 `cart_items`에 있고 기본 키는 `(user_id, sku_id)`입니다. [잠금과 영속성 규칙](../../../.claude/rules/architecture.md#도메인-이벤트와-잠금-순서)

## 주문서와 두 가지 주문 품목 단위

```mermaid
erDiagram
    checkouts ||..|{ checkout_items : checkout_id
    checkouts |o..o| orders : checkout_id
    orders ||..|{ order_items : order_id
    orders ||..|{ order_item_units : order_id
    order_items ||..|{ order_item_units : order_item_id

    checkouts {
        bigint id PK
        bigint user_id
        bigint user_coupon_id
        bigint order_id
        datetime expires_at
    }
    checkout_items {
        bigint id PK
        bigint checkout_id
        bigint sku_id
        bigint unit_price
        int quantity
    }
    orders {
        bigint id PK
        bigint user_id
        bigint checkout_id UK
        varchar status
        datetime payment_start_deadline
        datetime reservation_deadline
    }
    order_items {
        bigint id PK
        bigint order_id
        bigint sku_id
        bigint product_id
        bigint unit_price
        int quantity
    }
    order_item_units {
        bigint id PK
        bigint order_id
        bigint order_item_id
        bigint sku_id
        bigint product_id
        bigint unit_price
        bigint discount_amount
        bigint amount_after_discount
        datetime canceled_at
    }
```

- `checkouts`와 `checkout_items`는 고객이 결제하기 전에 확인한 품목, 단가, 수량과 예상 할인액을 저장합니다. 같은 주문서의 `checkout_items`에서는 `(checkout_id, sku_id)`가 유일합니다. `orders.checkout_id`의 유일 제약은 재요청으로 주문을 중복 생성하는 것을 막고, `checkouts.order_id`는 이미 생성한 주문을 재사용할 때 씁니다. 주문서와 그 품목을 정리한 뒤에는 주문에 과거의 주문서 ID가 남습니다.
- `checkout_items.sku_id`, `order_items.sku_id`, `order_item_units.sku_id`는 `skus.id`를, 주문의 품목·수량 행에 있는 `product_id`는 `products.id`를 가리킵니다. 주문서를 확정할 때 실제 SKU 가격을 다시 검사합니다. 주문이 만들어지면 상품명과 옵션 표시, 단가를 주문 품목에 남겨 이후 상품 편집이 주문 내역을 바꾸지 않게 합니다.
- `order_items`는 주문 내역에 표시할 **품목 줄**, `order_item_units`는 부분 취소 때 선택할 **낱개 수량 행**입니다. 260mm 두 개 중 한 개를 취소하면 한 행의 `canceled_at`만 기록하고 260mm SKU의 재고를 1개 올립니다. 각 수량 행은 `amount_after_discount + discount_amount = unit_price`를 만족합니다.
- `orders.line_item_count`는 품목 줄 수이고 `orders.canceled_unit_count`는 취소한 낱개 수입니다. `orders.representative_name`, `line_item_count`, `canceled_unit_count`, `canceled_amount`는 목록을 그릴 때 상세 테이블을 매번 집계하지 않도록 함께 기록합니다. 취소 수량·금액은 상세 취소와 같은 트랜잭션에서 갱신합니다. [주문 저장 코드](../../../services/order/infra/src/main/kotlin/com/commerce/order/ordering/infra/persistence/OrderPersistenceAdapter.kt)

## 결제 시도와 취소 요청

```mermaid
erDiagram
    orders ||..o{ payment_attempts : order_id
    orders ||..o{ order_cancel_requests : order_id
    orders ||..o{ expired_order_payment_recoveries : order_id
    payment_attempts ||..o{ pg_cancel_requests : attempt_id
    payment_attempts ||..o| expired_order_payment_recoveries : attempt_id

    orders {
        bigint id PK
        varchar status
        varchar active_attempt_id
        bigint total_amount
        bigint discount_amount
        bigint amount_after_discount
    }
    payment_attempts {
        varchar id PK
        bigint order_id
        varchar status
        varchar payment_key
        bigint user_coupon_id
        varchar usage_id
        bigint amount
        datetime approved_at
    }
    order_cancel_requests {
        bigint id PK
        bigint order_id
        varchar idempotency_key
        varchar fingerprint
        text unit_ids
        bigint refund_amount
    }
    pg_cancel_requests {
        varchar idempotency_key PK
        varchar attempt_id
        varchar payment_key
        datetime requested_at
        datetime completed_at
    }
    expired_order_payment_recoveries {
        varchar attempt_id PK
        bigint order_id
        datetime next_check_at
        int missing_checks
        bigint observed_balance
        datetime balance_checked_at
        datetime approved_at
    }
```

- 한 주문은 결제를 여러 번 준비할 수 있습니다. `payment_attempts.order_id`는 시도 이력의 소속을, `orders.active_attempt_id`는 주문에 바인딩한 시도를 표시합니다. `payment_attempts.id`는 내부 시도 ID이며 PG 요청의 주문 식별자와 승인 멱등키로도 쓰입니다. `payment_key`는 PG가 발급한 결제 식별자입니다.
- `payment_start_deadline`은 결제 시도를 준비하거나 주문을 `PENDING`에서 `PAYING`으로 바꿀 수 있는 기한입니다. 이미 `PAYING`으로 바뀐 시도의 PG 호출과 결과 반영은 재고 확보 기한인 `reservation_deadline`을 기준으로 판단합니다. 일부 기존 행에서 `reservation_deadline`이 비어 있으면 `created_at`을 기준으로 기한을 계산합니다.
- `order_cancel_requests`는 **고객 요청 단위**로 처리 계획과 응답을 보관합니다. `(order_id, idempotency_key)`가 유일하고, 같은 키가 돌아오면 `fingerprint`로 같은 요청인지 확인합니다. `unit_ids`는 선택한 `order_item_units.id` 목록을 직렬화한 값입니다.
- `pg_cancel_requests`는 **PG 호출 단위**로 보낼 키와 금액, 사유, 완료 시각을 보관합니다. 주문 취소와 기한 뒤 승인 취소는 PG 호출 기록을 사용할 수 있습니다. 고객 취소 요청과 PG 호출 기록 사이에 직접 참조 컬럼은 없습니다. [취소 처리 코드](../../../services/order/core/src/main/kotlin/com/commerce/order/cancel/application/CancelOrderService.kt)
- `expired_order_payment_recoveries`는 만료된 주문에서 PG 결과를 확인할 결제 시도를 하나씩 보관합니다. 승인 여부를 아직 모르는 시도도 들어갑니다. 늦은 승인을 확인하면 PG에 취소를 요청하고, 결과를 확인할 때까지 이 행을 사용합니다. `next_check_at`이 비어 있으면 정기 조회 대상에서 빠집니다. [만료 주문의 결제 복구 코드](../../../services/order/core/src/main/kotlin/com/commerce/order/reconciliation/application/ReconcileExpiredOrderPaymentsService.kt)

## 주문·상품 이벤트와 쿠폰 사용 명령

```mermaid
erDiagram
    orders ||..o{ order_outbox_events : order_id
    orders ||..o{ coupon_usage_commands : order_id
    products ||..o{ product_outbox_events : product_id

    orders {
        bigint id PK
    }
    products {
        bigint id PK
    }
    order_outbox_events {
        bigint id PK
        char event_id UK
        bigint order_id
        bigint user_id
        varchar status
    }
    coupon_usage_commands {
        bigint id PK
        bigint order_id
        varchar usage_id
        varchar command
        varchar status
    }
    product_outbox_events {
        bigint id PK
        char event_id UK
        bigint product_id
        bigint version
        varchar status
    }
```

`order_outbox_events`와 `product_outbox_events`는 업무 변경과 같은 트랜잭션에 기록하는 Kafka 발행용 아웃박스입니다. 생성 후 7일이 지나고 `PUBLISHED`인 행은 정리합니다. `id`는 DB 행 순서, `event_id`는 메시지 식별자입니다. `product_outbox_events`의 `(product_id, version)`도 유일합니다. `coupon_usage_commands`는 쿠폰 사용 확정·해제·복원 명령을 기록하고, Kafka 발행 뒤 쿠폰 서비스의 처리 결과까지 추적합니다. [메시지 계약](../../contracts/README.md)

## 대사와 배치 임대

```mermaid
erDiagram
    reconciliation_runs ||..o{ reconciliation_items : run_id
    payment_attempts |o..o{ reconciliation_items : attempt_id

    reconciliation_runs {
        bigint id PK
        varchar kind
        datetime window_from
        datetime window_to
        datetime finished_at
    }
    reconciliation_items {
        bigint id PK
        bigint run_id
        varchar attempt_id
        varchar issue
        varchar action
    }
    payment_attempts {
        varchar id PK
    }
```

- `reconciliation_runs`는 최근 거래 점검(`ReconcileTransactionsService`, `kind`=`TRANSACTION`)과 거래대사(`SETTLEMENT`)의 실행과 범위를, `reconciliation_items`는 차이가 난 항목과 양쪽 기록, 후속 조치를 보관합니다. PG 쪽에만 있는 결제도 기록하므로 `attempt_id` 값이 있어도 대응하는 내부 시도 행이 없을 수 있습니다. [최근 거래 점검 코드](../../../services/order/core/src/main/kotlin/com/commerce/order/reconciliation/application/ReconcileTransactionsService.kt) · [거래대사 코드](../../../services/order/core/src/main/kotlin/com/commerce/order/reconciliation/application/ReconcileSettlementsService.kt)
- `shedlock`은 배치 중복 실행을 막는 운영 테이블입니다. 작업 이름 `name`이 기본 키이고, `lock_until`과 `locked_by`로 잠금 기한과 소유 인스턴스를 추적합니다. 개별 아웃박스 행의 `lease_until`은 릴레이에서 맡은 작업을 회수하기 위한 값입니다.

## 다른 서비스에서 가져온 식별자

- `carts`, `cart_items`, `checkouts`, `orders`, `order_cancel_requests`, `order_outbox_events`의 `user_id`는 user 서비스의 사용자 ID입니다.
- `checkouts.user_coupon_id`는 주문서에서 고른 쿠폰, `payment_attempts.user_coupon_id`는 실제 시도에서 다루는 쿠폰입니다. `payment_attempts.usage_id`와 `coupon_usage_commands.usage_id`는 order가 만든 쿠폰 사용 식별자입니다. 예약이 도착하기 전에 해제 명령을 보낼 수 있으므로, 명령을 기록할 때 쿠폰 사용 행이 이미 존재한다고 가정하지 않습니다. [서비스 간 참조](../04-data.md)

## 용어와 구조 검토

- **판매 가능 수량과 품목 줄 수.** `available_quantity`는 새 주문에 쓸 수 있는 수량입니다. `line_item_count`는 품목 줄 수, `canceled_unit_count`는 취소한 낱개 수입니다. 신발 한 줄에서 수량 2개를 샀다면 품목 줄 수는 1입니다.
- **할인 후 금액과 승인 상태.** `orders.amount_after_discount`는 미승인 주문에도 예상 결제액을 저장하고, 승인 시작 때 할인 반영 후 금액으로 갱신합니다. `order_item_units.amount_after_discount`도 할인 후 금액이며, 둘 다 환불액을 빼기 전 값입니다. 기존 주문 응답의 `paidAmount`는 이 값을 그대로 제공합니다. 매출을 집계할 때는 결제 시도의 승인 상태와 승인 시각을 함께 봅니다. 예정액과 승인액을 별도로 조회해야 하는 요구가 생기면 두 의미를 분리할 수 있습니다. [주문 조회·상태 반영 코드](../../../services/order/infra/src/main/kotlin/com/commerce/order/ordering/infra/persistence/repository/OrderQueryRepository.kt) · [매출 집계 코드](../../../services/order/infra/src/main/kotlin/com/commerce/order/ordering/infra/persistence/repository/ProductSalesQueryRepository.kt)
- **구조를 유지할 이유.** 주문 수량 행이 있어 부분 취소의 금액 배분과 정확한 SKU 복원이 가능합니다. 주문 생성 시 수량만큼 행을 쓰는 비용이 있으므로 큰 장바구니에서 실제 잠금·쓰기 비용을 측정할 때 함께 봅니다. 취소 요청의 `unit_ids`는 현재 재개에 필요한 선택 목록입니다. 수량 행별 취소 이력을 운영에서 자주 역조회하는 요구가 생기면 연결 테이블을 검토할 수 있습니다.
- **SKU 잠금 중 쓰기.** 주문 한 건에서 품목은 최대 50줄, 수량은 최대 300개입니다. 주문과 품목의 ID를 받은 뒤 수량 행은 한 SQL에서 삽입합니다. 이 세 종류에 한해 최대 351문장이던 구조를 최대 52문장으로 줄였습니다. 저장 순서와 주문 트랜잭션은 유지합니다. 처리량과 잠금 시간의 변화는 별도 부하 측정 대상입니다. [장바구니 한도](../../../services/order/core/src/main/kotlin/com/commerce/order/cart/domain/CartLimits.kt) · [주문 저장](../../../services/order/infra/src/main/kotlin/com/commerce/order/ordering/infra/persistence/OrderPersistenceAdapter.kt)
- **재고 조정과 복원.** 관리자가 입력하는 수량은 1,000만까지 허용합니다. 이미 확보된 1개가 돌아오면 판매 가능 수량은 1,000만 1개입니다. DB는 음수만 거절하고, 저장과 읽기 응답은 64비트 정수를 사용합니다. [주문 초기 스키마](../../../services/order/infra/src/main/resources/db/migration/V1__init.sql) · [만료 재고 복원](../../../services/order/infra/src/main/kotlin/com/commerce/order/ordering/infra/persistence/repository/OrderQueryRepository.kt)
- **금액과 취소 키.** 주문 행은 `amount_after_discount = total_amount - discount_amount`를 만족하고 누적 환불액은 `amount_after_discount`를 넘지 않아야 합니다. 취소 멱등키는 주문별 유일 키이며 대소문자를 포함해 그대로 비교합니다. 같은 키에 어떤 본문과 결과가 대응하는지는 취소 서비스가 확인합니다. [금액 CHECK와 키 비교 규칙](../../../services/order/infra/src/main/resources/db/migration/V1__init.sql)
- **키 두 개를 동시에 관리하는 구간.** 주문서에서 주문을 재사용할 때는 `checkouts.order_id`, 중복 주문을 막을 때는 `orders.checkout_id`를 사용합니다. 주문서 정리가 있으므로 이 관계는 장기 보존되는 주문 이력과 수명이 다릅니다. 이 경로를 변경할 때는 같은 주문서 재요청과 정리 후 읽기를 함께 확인합니다.
