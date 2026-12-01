# 02. 컨테이너: 배포 단위·저장소·토픽

[← 아키텍처 안내](README.md) · [이전: 01 컨텍스트](01-context.md) · [다음: 03 런타임 →](03-runtime.md)

> **결론:** 배포 단위는 **jar 7개 / 실행 단위 10개(api·worker 분리 포함)**입니다. jar는 gateway·user·order·coupon·notification·catalog·display이고, order·coupon·catalog는 같은 jar를 `api`와 `worker`로 나눠 띄웁니다. 서비스는 각자 저장소를 소유하고 서로의 모듈에 의존하지 않으며, **서비스 사이 동기 호출은 order → coupon `reserve`와 catalog·display → order 읽기뿐이고 나머지는 Kafka 토픽 5개**입니다.

**이 문서가 답하는 질문:** 무엇이 따로 배포되고, 누가 어떤 저장소·토픽을 소유하며, 누가 누구를 부르나.

## 1. 구성도 — 동기 호출은 두 종류, 나머지는 Kafka 토픽 5개

그림을 동기 HTTP와 Kafka 둘로 나눴고, 저장소는 그림에서 빼서 2절 표에 두었습니다. 포트는 루트 [README](../../README.md#서비스포트토픽)를 봅니다.

**(가) 동기 HTTP: gateway와 서비스 호출.** 화살표는 모두 HTTP입니다. gateway는 바깥 요청을 서비스 6개로 라우팅하고, 서비스끼리는 `/internal` 호출 둘뿐입니다(order → coupon `reserve`, catalog·display → order 읽기). **gateway는 요청 제한 카운터를 coupon의 Redis에 함께 씁니다(소유는 coupon).** order·coupon·notification·display는 JWT 검증을 위해 user의 [JWKS](README.md#2-용어--이-문서들에-자주-나오는-말)를 읽지만 선이 많아 생략했습니다.

```mermaid
flowchart TB
    client(["구매자·관리자"])
    gw["gateway<br/>(요청 제한 Redis는 coupon 것을<br/>함께 씀, 소유 아님)"]
    user["user"]
    order["order"]
    coupon["coupon"]
    notif["notification"]
    catalog["catalog"]
    display["display"]
    pg["결제 PG (가짜)"]:::ext
    vendor["문자·푸시 업체 (가짜)"]:::ext

    client --> gw
    gw --> user & order & coupon & notif & catalog & display
    order -->|"POST /internal/v1/coupons/<br/>{id}/reserve"| coupon
    catalog -->|"/internal 읽기"| order
    display -->|"/internal 읽기"| order
    order <-->|"승인·조회 / 웹훅"| pg
    notif -->|"발송"| vendor

    classDef ext stroke-dasharray: 4 3
```

**(나) Kafka 토픽: 누가 누구에게 발행하나.** 점선은 Kafka입니다. C4 권고에 따라 브로커를 상자 하나로 그리지 않고 화살표에 `via 토픽명`을 적었습니다([C4: 큐와 토픽](https://c4model.com/abstractions/queues-and-topics)은 토픽을 컨테이너로 그리는 방법과 `via` 표기를 둘 다 인정합니다). 소비 그룹·계약 파일은 4절 표입니다.

```mermaid
flowchart LR
    order["order"]
    coupon["coupon"]
    notif["notification"]
    catalog["catalog"]

    order -.->|"via coupon-usage-commands"| coupon
    coupon -.->|"via coupon-usage-results"| order
    coupon -.->|"via coupon-issue-requests<br/>(coupon 자신이 소비)"| coupon
    order -.->|"via order-events"| notif
    order -.->|"via order-events"| catalog
    order -.->|"via product-events"| catalog
```

## 2. 서비스 — 책임·저장소·실행 단위

| 서비스 | 책임 | 소유하는 저장소 | 실행 역할 | 코드 |
|---|---|---|---|---|
| gateway | 바깥 API 라우팅, Redis 요청 제한, `/internal` 미노출 | 없음. 요청 제한 카운터는 coupon의 Redis에 함께 씀(소유 아님) | 나누지 않음 | `services/gateway/app` |
| user | 가입·로그인, JWT(RS256) 발급, 공개 키(JWKS) 제공 | MySQL `user_db` | 나누지 않음 | `services/user` |
| order | 상품·[SKU](README.md#2-용어--이-문서들에-자주-나오는-말)(재고·가격 원본), 장바구니, 주문, 결제·취소·[대사](README.md#2-용어--이-문서들에-자주-나오는-말), 쿠폰 명령·주문 사건·상품 사건의 [outbox 릴레이](README.md#2-용어--이-문서들에-자주-나오는-말), 내부 읽기 API | MySQL `order_db` | 프로필 없음(전부)·`api`·`worker` | `services/order` |
| coupon | 쿠폰 발급·사용(reserve는 HTTP, confirm·release·restore는 Kafka 명령), 선착순 응모·대기열 | MySQL `coupon_db`, Redis(선착순 판정). gateway의 요청 제한도 이 Redis를 씀 | 프로필 없음(전부)·`api`·`worker` | `services/coupon` |
| notification | 주문 사건 수신([inbox](README.md#2-용어--이-문서들에-자주-나오는-말) 중복 제거), 알림 발송·재시도 | MySQL `notification_db` | 나누지 않음 | `services/notification` |
| catalog | 상품 검색·인기 순위(읽기 전용, 결과는 후보·파생 데이터) | OpenSearch 색인, 랭킹 전용 Redis. DB 없음 | 프로필 없음(전부)·`api`·`worker` | `services/catalog` |
| display | 전시 지면(기획전) 편집(ADMIN)과 고객 조회 | MySQL `display_db`, 전시 전용 Redis(카드 캐시) | 나누지 않음, 같은 jar를 여러 대 | `services/display` |

실행 단위 10개는 나누지 않는 4개(gateway·user·notification·display)와 나누는 3개(order·coupon·catalog)의 `api`·`worker` 6개를 더한 것입니다. 역할 프로필을 안 주면(기본) 한 프로세스가 둘을 겸해서 로컬에서는 7개로 뜨고, `api` 프로필이면 HTTP만, `worker` 프로필이면 스케줄러·Kafka 소비자만 뜹니다([서버 분리](../../.claude/rules/architecture-edge.md#서버-분리와-내부-호출)).

각 서비스는 `core`(domain·application), `infra`, `app`(presentation·조립) 세 모듈이고 gateway만 `app`뿐입니다. 서비스끼리 모듈을 공유하지 않습니다([아키텍처 규칙](../../.claude/rules/architecture.md#서비스와-모듈)). `app`을 진입점과 presentation으로 더 나누지 않은 이유는 [ADR 0011](../adr/0011-keep-core-infra-app-with-archunit.md)입니다.

## 3. 통신 — 누가 누구를 동기로 부르나

동기 호출만 적습니다. 토픽 발행·구독과 소비 그룹은 4절입니다.

| 서비스 | 동기로 부르는 곳 | 동기로 받는 곳 |
|---|---|---|
| gateway | 서비스 6개(`gateway.upstream.<서비스>` 주소 하나씩) | 클라이언트 |
| user | – | 클라이언트, 다른 서비스의 JWKS 조회 |
| order | coupon `POST /internal/v1/coupons/{id}/reserve`(3초 기한, [서킷](README.md#2-용어--이-문서들에-자주-나오는-말) `coupon`), 결제 PG(서킷 `tosspayments`) | 클라이언트, PG [웹훅](README.md#2-용어--이-문서들에-자주-나오는-말), catalog·display의 `/internal/**`(서비스 토큰) |
| coupon | – | 클라이언트, order의 `/internal/**`(서비스 토큰) |
| notification | 업체(서킷 `message-vendor`) | 클라이언트 |
| catalog | order `/internal/v1/products`·`/internal/v1/products/scan`·`/internal/v1/products/search`·`/internal/v1/product-sales`(서킷 `order-confirm`·`order-ranking`), OpenSearch | 클라이언트 |
| display | order `/internal/v1/display/products`(서킷 `order-display`) | 클라이언트 |

## 4. 토픽 — 5개, 소유는 발행하는 쪽

토픽 소유 = 메시지 형식과 운영을 책임지는 쪽(발행하는 서비스)입니다. 모두 파티션 3(로컬은 서비스별 `KafkaTopicConfig`, 운영은 IaC)이고 복제 수·보존은 [05](05-deployment-aws.md) 3.1에 있으며, 실패한 소비는 [DLT](README.md#2-용어--이-문서들에-자주-나오는-말) `<토픽>.DLT`로 갑니다(catalog 랭킹은 `order-events.catalog-ranking.DLT`). 키·소비 그룹의 정본 표는 루트 [README](../../README.md#서비스포트토픽)이고, 아래 표는 거기에 계약 파일 위치를 더한 것입니다.

| 토픽 | 키 | 소유 → 소비(그룹) | 시험 fixture · 계약 스키마 |
|---|---|---|---|
| `order-events` | `orderId` | order → notification(`notification`), catalog 랭킹(`catalog-ranking`) | [fixture](../../tests/support/src/main/resources/contracts/order-events/v1/) · [스키마](../contracts/schemas/order-events/v1/) |
| `coupon-usage-commands` | `orderId` | order → coupon(`coupon-usage`) | [fixture](../../tests/support/src/main/resources/contracts/coupon-usage-commands/v1/) · [스키마](../contracts/schemas/coupon-usage-commands/v1/) |
| `coupon-usage-results` | `orderId` | coupon → order(`order-coupon-results`) | [fixture](../../tests/support/src/main/resources/contracts/coupon-usage-results/v1/) · [스키마](../contracts/schemas/coupon-usage-results/v1/) |
| `coupon-issue-requests` | `templateId` | coupon → coupon(`coupon-issuer`) | [fixture](../../tests/support/src/main/resources/contracts/coupon-issue-requests/v1/ISSUE_REQUEST.json) · [스키마](../contracts/schemas/coupon-issue-requests/v1/ISSUE_REQUEST.schema.json) |
| `product-events` | `productId` | order → catalog 색인(`catalog-indexer`) | [fixture](../../tests/support/src/main/resources/contracts/product-events/v1/) · [스키마](../contracts/schemas/product-events/v1/) |

토픽마다 왜 있고 어떤 순서로 오가는지는 [03-runtime](03-runtime.md)의 흐름 4개와 5절 「한눈에」 표입니다. 전달·복구 규칙은 [전송 계약](../../.claude/rules/architecture-messaging.md#현재-전송-계약), 병목·유실 판단은 [ADR 0001](../adr/0001-outbox-relay-bottleneck.md)·[0003](../adr/0003-first-come-coupon-loss.md)입니다.

## 5. 저장소 버전과 도구 — 버전의 정본은 시험 이미지

| 저장소 | 쓰는 것 | 버전의 정본 |
|---|---|---|
| MySQL | JPA(order·coupon·notification은 Querydsl 추가), Flyway(서비스마다 `V1__init.sql`) | `tests/images.properties`의 `mysql:8.4.13.1`(Aurora MySQL 8.4가 있음) |
| Kafka | 발행 `acks=all`·[멱등](README.md#2-용어--이-문서들에-자주-나오는-말) 프로듀서, 수동 ack 소비 | `tests/images.properties`의 `apache/kafka:4.1.1`(MSK가 4.1.x 지원) |
| Redis 호환(Valkey) | 쿠폰·요청 제한(6379), 랭킹(6380, `noeviction`), 전시(6381, `allkeys-lru`) | `tests/images.properties`의 `valkey/valkey:9.0.8-alpine3.24`(ElastiCache Valkey 9.0, 해시 필드 만료는 9.0부터) |
| OpenSearch | nori 분석기, 별칭 `products`·`products-visible` | `tests/images.properties`의 3.9.0(OpenSearch Service 지원 최신), 클라이언트 `opensearch-java` 3.10.0은 유지 |
| 앱 | Kotlin 2.3.21, Spring Boot 4.1.3, JDK 25 툴체인 | `gradle/libs.versions.toml` |
