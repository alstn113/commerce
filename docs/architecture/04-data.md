# 04. 데이터: 누가 무엇을 소유하나

[← 아키텍처 안내](README.md) · [이전: 03 런타임](03-runtime.md) · [다음: 05 AWS 배포 →](05-deployment-aws.md)

> **결론:** 서비스마다 자기 MySQL 스키마(`order_db`·`coupon_db`·`notification_db`·`user_db`·`display_db`)를 소유하고, catalog는 DB 없이 OpenSearch·Redis만 갖습니다. **외래 키는 한 개도 없고**(잠금 순서 때문에 일부러), 서비스 사이는 ID 값·Kafka 사건·내부 HTTP 읽기로만 참조합니다. 아래 ERD의 `참조`·`외부`는 물리 제약이 아니라 **논리 참조**입니다.

**이 문서가 답하는 질문:** 어떤 데이터가 어느 서비스의 원본이고, 서비스 사이는 무엇으로 이어지며, Redis·OpenSearch에는 무엇을 두나.

스키마의 정본은 `services/<서비스>/infra/src/main/resources/db/migration/V1__init.sql`입니다(배포 전이라 새 마이그레이션을 쌓지 않고 `V1`을 직접 고칩니다). 전 컬럼은 그 파일을 보고, 여기에는 테이블·키·논리 참조 컬럼만 둡니다. 외래 키를 두지 않는 이유는 `order` 스키마 맨 위 주석과 [아키텍처 규칙](../../.claude/rules/architecture.md#트랜잭션과-영속성)(자식 행을 쓸 때 부모에 공유 잠금이 걸려 잠금 순서가 어긋남)입니다. 서비스가 서로의 데이터 저장소를 직접 읽지 않는 점은 [database-per-service](https://docs.aws.amazon.com/prescriptive-guidance/latest/modernization-data-persistence/database-per-service.html)의 정의와 같습니다.

## 1. 서비스별 소유 — 원본은 한 곳, 파생은 잃어도 복구

| 서비스 | 원본(system of record) | 파생·캐시(잃어도 복구) |
|---|---|---|
| order | 상품·SKU(재고·가격), 장바구니, 주문·결제 시도·PG 취소 요청, outbox 3종, 대사 기록 | 없음 |
| coupon | 쿠폰 템플릿·발급·사용·명령 기록·선착순 응모(DB가 원장) | Redis 선착순 판정(거름망) |
| notification | 알림, 수신 기록(inbox) | – |
| user | 사용자 계정(BCrypt 해시) | – |
| display | 전시 지면·구좌·편성 | Redis 카드 값, 인스턴스 로컬 캐시 |
| catalog | 없음(읽기 전용) | OpenSearch 색인, Redis 랭킹 |
| gateway | 없음 | 요청 제한 카운터 |

**ERD 범례:** 왼쪽 칸은 `기본키`(PK), `유일키`(UK), `참조`(같은 서비스 안의 논리 FK), `외부`(다른 서비스의 값을 가리키는 논리 참조, 5절)이고, 오른쪽 칸(`PK`·`FK`·`UK`)은 겹치는 종류입니다. 타입·상태·금액 같은 나머지 컬럼은 그리지 않았습니다.

## 2. order(`order_db`) — 상품, 결제, outbox, 대사 네 덩어리

상품·재고·장바구니:

```mermaid
erDiagram
    products ||--o{ skus : "product_id"
    carts ||--o{ cart_items : "user_id"
    skus ||--o{ cart_items : "sku_id"

    products {
        기본키 id
    }
    skus {
        기본키 id
        참조 product_id UK
        유일키 first_option_value
        유일키 second_option_value
    }
    carts {
        기본키 user_id
    }
    cart_items {
        기본키 user_id FK
        기본키 sku_id FK
    }
```

`skus`의 유일 키는 (`product_id`, `first_option_value`, `second_option_value`) 묶음입니다. 재고·가격의 원본은 `skus`입니다.

주문서(checkout)와 결제:

```mermaid
erDiagram
    checkouts ||--o{ checkout_items : "checkout_id"
    checkouts ||--o| orders : "checkout_id(유일)"
    orders ||--o{ order_items : "order_id"
    orders ||--o{ order_units : "order_id"
    order_items ||--o{ order_units : "item_id"
    orders ||--o{ payment_attempts : "order_id"
    orders ||--o{ order_cancel_requests : "order_id"
    payment_attempts ||--o{ pg_cancel_requests : "attempt_id"

    checkouts {
        기본키 id
        외부 user_id
        외부 user_coupon_id
        참조 order_id
    }
    checkout_items {
        기본키 id
        참조 checkout_id
        참조 sku_id
    }
    orders {
        기본키 id
        외부 user_id
        유일 checkout_id
        참조 active_attempt_id
    }
    order_items {
        기본키 id
        참조 order_id
        참조 sku_id
        참조 product_id
    }
    order_units {
        기본키 id
        참조 order_id
        참조 item_id
    }
    payment_attempts {
        기본키 id
        참조 order_id
        외부 user_coupon_id
        외부 usage_id
    }
    pg_cancel_requests {
        기본키 idempotency_key
        참조 attempt_id
    }
    order_cancel_requests {
        기본키 id
        유일 order_id_idempotency_key
        외부 user_id
    }
```

주문서(`checkouts`)는 장바구니에서 고른 줄의 품목·단가·수량을 얼려 둔 기록(유효 30분, `OPEN` → `ORDERED`)이고 `checkout_items`가 줄입니다. 쿠폰은 잡지 않고 고른 쿠폰 id와 계산된 할인액만 저장합니다. `orders.checkout_id`가 유일 키라 주문서 하나에 주문은 하나이고, 이것이 결제하기의 멱등키입니다(`checkouts.order_id`는 읽기용 역참조). 만료 하루 뒤 정리 배치가 주문서를 지웁니다. `payment_attempts.id`는 PG 멱등키로도 쓰고, `orders.active_attempt_id`는 지금 진행 중인 시도입니다. `order_items.sku_id`·`product_id`는 주문 때의 `skus`·`products` ID이고, `order_units.canceled_at`이 NULL이면 활성 수량입니다. `order_cancel_requests`는 고객의 취소 요청 하나(`Idempotency-Key`)가 고른 수량 행 ID(`unit_ids`), 요청 본문 지문(`fingerprint`), 끝난 뒤의 환불액(`refund_amount`)을 `(order_id, idempotency_key)` 유일 키로 남겨, 응답만 잃고 다시 온 같은 요청이 다음 수량을 또 환불하지 않게 합니다.

outbox(coupon_commands·order_events·product_events):

```mermaid
erDiagram
    orders ||--o{ coupon_commands : "order_id"
    orders ||--o{ order_events : "order_id"
    products ||--o{ product_events : "product_id"

    orders {
        기본키 id
    }
    products {
        기본키 id
    }
    coupon_commands {
        기본키 id
        참조 order_id
        외부 usage_id
    }
    order_events {
        기본키 id
        유일키 event_id
        참조 order_id
        외부 user_id
    }
    product_events {
        기본키 id
        유일키 event_id
        참조 product_id UK
        유일키 version
    }
```

세 표는 같은 모양의 outbox입니다. 상태(`status`)와 임대(`lease_until`)로 릴레이가 집고, 사건 표는 `event_id`가 유일하며 `product_events`는 (`product_id`, `version`)도 유일합니다.

대사:

```mermaid
erDiagram
    reconciliation_runs ||--o{ reconciliation_items : "run_id"
    payment_attempts ||--o{ reconciliation_items : "attempt_id"

    reconciliation_runs {
        기본키 id
    }
    reconciliation_items {
        기본키 id
        참조 run_id
        참조 attempt_id
    }
    payment_attempts {
        기본키 id
    }
```

## 3. coupon(`coupon_db`) — 템플릿·발급·사용·선착순 응모

```mermaid
erDiagram
    coupon_templates ||--|| coupon_template_stats : "template_id"
    coupon_templates ||--o{ user_coupons : "template_id"
    coupon_templates ||--o{ first_come_entries : "template_id"
    user_coupons ||--o{ coupon_usages : "user_coupon_id"
    user_coupons |o--o| first_come_entries : "user_coupon_id"
    coupon_usages ||--o{ coupon_usage_commands : "usage_id"

    coupon_templates {
        기본키 id
    }
    coupon_template_stats {
        기본키 template_id FK
    }
    user_coupons {
        기본키 id
        외부 user_id
        참조 template_id
        유일키 issue_key
        참조 source_usage_id UK
    }
    coupon_usages {
        기본키 usage_id
        외부 order_id
        외부 payment_attempt_id UK
        참조 user_coupon_id UK
    }
    coupon_usage_commands {
        기본키 usage_id FK
        기본키 sequence
    }
    first_come_entries {
        기본키 template_id FK
        기본키 user_id
        참조 user_coupon_id
    }
```

`user_coupons.issue_key`가 유일해서 1인 1장이 지켜지고, `source_usage_id`는 보상 쿠폰이 어느 사용에서 나왔는지 가리킵니다. `coupon_usages.usage_id`는 `결제시도ID_쿠폰ID` 모양이고, 같은 결제 시도와 같은 쿠폰의 사용 기록은 하나만 만들어집니다(`payment_attempt_id`+`user_coupon_id` 유일).

## 4. notification·user·display — 작은 스키마 셋

```mermaid
erDiagram
    inbox ||--o| notifications : "event_id"

    inbox {
        기본키 event_id
        외부 order_id
    }
    notifications {
        기본키 id
        참조 event_id UK
        외부 user_id
        외부 order_id
    }
```

```mermaid
erDiagram
    users {
        기본키 id
        유일키 email
    }
```

```mermaid
erDiagram
    display_pages ||--o{ display_sections : "page_id"
    display_sections ||--o{ display_items : "section_id"

    display_pages {
        기본키 id
    }
    display_sections {
        기본키 id
        참조 page_id
    }
    display_items {
        기본키 id
        참조 section_id UK
        외부 product_id UK
    }
```

catalog는 DB가 없어 ERD를 그리지 않았습니다. 저장소는 6절입니다.

## 5. 서비스 사이의 논리 참조 — 값으로만 잇는다

ERD의 `외부` 컬럼이 무엇을 가리키는지는 이 표가 유일한 정본입니다.

| 참조하는 쪽 | 가리키는 쪽 | 값이 오는 길 | 어긋나면 |
|---|---|---|---|
| order `orders.user_id`·`carts.user_id`·`cart_items.user_id`·`order_events.user_id` | user `users.id` | JWT `sub`를 그대로 씀(user를 부르지 않음) | 확인하지 않음. 가입 삭제 기능이 없음 |
| order `payment_attempts.user_coupon_id`·`usage_id`, `coupon_commands.usage_id` | coupon `user_coupons.id`, `coupon_usages.usage_id` | `usage_id`는 order가 `결제시도ID_쿠폰ID`로 만들어 reserve 요청에 실음 | 쿠폰이 멱등으로 처리, 결과 사건은 `usageId`·`orderId`·`type`이 같아야 반영 |
| coupon `coupon_usages.order_id`·`payment_attempt_id` | order `orders.id`, `payment_attempts.id` | reserve 요청 본문 | 쿠폰 쪽은 값만 보관하고 order를 조회하지 않음 |
| coupon `user_coupons.user_id`·`first_come_entries.user_id` | user `users.id` | JWT `sub` | 위와 같음 |
| notification `notifications.user_id`·`order_id`, `inbox.order_id`·`event_id` | user, order, `order_events.event_id` | `order-events` 사건의 값. `eventId`로 중복 제거 | 사건을 못 받으면 알림이 없음. order가 재발행 |
| display `display_items.product_id` | order `products.id` | 조회 때 order `/internal/v1/display/products`로 이름·가격·판매 상태를 조립해 Redis에 캐시 | order는 없는 상품 ID를 응답에서 생략하고, 캐시 카드는 120초 안에서만 제공 |
| catalog 색인 `productId`, 랭킹 member | order `products.id` | `product-events`(색인), `order-events`(랭킹), order 내부 읽기 API(재확인·재구축) | 재색인·재구축이 보정. 검색 응답은 order에서 가격·상태를 다시 확인 |

## 6. Redis·OpenSearch·Kafka — 잃으면 어떻게 복구하나

| 저장소 | 쓰는 서비스 | 무엇을 두나 | 이름 | 잃으면 |
|---|---|---|---|---|
| Redis 6379(쿠폰용) | coupon | 선착순 한도·응모자·순번·대기열(ZSET)·입장권 | `fc:{<템플릿 ID>}:max·count·queue·passes·admit·seq·entries` | 접수를 닫고 DB 기준으로 다시 엶([ADR 0003](../adr/0003-first-come-coupon-loss.md)) |
| 같은 Redis(기본 설정) | gateway | 요청 제한 카운터 | Spring Cloud Gateway가 만듦 | 제한 없이 통과 |
| Redis 6380(랭킹용, `noeviction`) | catalog | 1시간 버킷 24개, 사건 중복 제거 키, 인기 스냅샷 | `catalog:ranking:{popular}:bucket:<n>`·`applied:<eventId>`·`snapshot:v1`·`meta` | 1시간 주기 재구축이 유일한 보정 |
| Redis 6381(전시용, `allkeys-lru`) | display | 지면 카드 값 | `display:exhibition:v1:<지면 ID>` | 잃어도 무해, 직접 조립 |
| OpenSearch 9200 | catalog | 상품 색인: `productId`·`name`(nori)·`category`·`price`·`status`·`version`·`occurredAt`·`indexedAt` | 인덱스 `products-v<N>`, 별칭 `products`(쓰기)·`products-visible`(판매중만) | 전체 재색인으로 order DB에서 복구 |
| Kafka | 전부 | 토픽 5개와 DLT | [02-containers](02-containers.md) 4절 | outbox 행이 남아 있어 order·coupon이 재발행 |

랭킹 Redis가 클러스터·센티넬 접속이거나 `noeviction`이 아니면 catalog가 기동을 거절합니다(`RankingRedisGuard`). 쿠폰 Redis와 인스턴스를 나누는 일은 앱이 검사하지 않고 배포 설정(용도별 ElastiCache 3개, [05](05-deployment-aws.md))이 지킵니다. 캐시(직렬화한 값)의 키에만 `v1` 세그먼트를 두고 상태 키(`fc:…`·버킷·`applied`·`meta`)에는 두지 않습니다([ADR 0007](../adr/0007-versioning.md)). 키·매핑의 정본은 `services/*/infra`의 `RankingKeys.kt`·`FirstComeRedisKeys.kt`·`ExhibitionRedisKeys.kt`·`products-mappings.json`입니다.
