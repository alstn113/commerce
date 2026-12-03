# 02. 컨테이너: 배포 단위·저장소·토픽

[← 아키텍처 안내](README.md) · [이전: 01 컨텍스트](01-context.md) · [다음: 03 런타임 →](03-runtime.md)

서비스 7개는 각각 별도의 jar로 배포합니다. 로컬에서는 서비스마다 프로세스 하나를 띄웁니다. order·coupon·catalog의 API와 worker를 분리하면 실행 단위가 10개입니다.

## 1. 구성도 — 서비스 사이의 동기 호출, 나머지는 Kafka 토픽 5개

**동기 HTTP 호출.** order는 주문서를 보여 줄 때 coupon에서 할인액을 조회하고, 구매자가 쿠폰을 선택해 결제하면 사용을 예약합니다. catalog와 display는 order에서 상품 원본을 읽습니다. notification은 user에서 수신 주소를 조회합니다. JWT 검증에 필요한 user의 공개 키(JWKS) 조회는 그림에서 생략했습니다.

```mermaid
flowchart TB
    client(["구매자·관리자"])
    gw["gateway"]
    user["user"]
    order["order"]
    coupon["coupon"]
    notif["notification"]
    catalog["catalog"]
    display["display"]
    pg["토스페이먼츠 (로컬 모의 서버)"]:::ext
    vendor["Amazon SES 거래 메일 (로컬 모의 서버)"]:::ext

    client --> gw
    gw --> user & order & coupon & notif & catalog & display
    order -->|"할인 조회 · 사용 예약"| coupon
    catalog -->|"/internal 읽기"| order
    display -->|"/internal 읽기"| order
    order -->|"승인·조회·취소"| pg
    pg -.->|"웹훅"| gw
    notif -->|"수신 주소"| user
    notif -->|"발송"| vendor

    classDef ext stroke-dasharray: 4 3
```

**Kafka 메시지.** 화살표는 발행 서비스에서 소비 서비스로 향합니다. 키와 소비 그룹은 4절 표에 있습니다.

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

## 2. 서비스 책임과 실행 단위

저장소 배치와 서비스별 DB 이름은 [로컬 인프라 구성도](local-infrastructure.md)에서 확인할 수 있습니다.

### 서비스별 포트

| 서비스 | 책임 | 실행 역할 | 포트 (관리 포트) |
|---|---|---|---|
| gateway | 바깥 API 라우팅, Redis 요청 제한, `/internal` 미노출 | 나누지 않음 | 8000 (9000) |
| user | 가입·로그인, JWT(RS256) 발급, 공개 키(JWKS) 제공 | 나누지 않음 | 8083 (9083) |
| order | 상품·[SKU](README.md#2-용어--이-문서들에-자주-나오는-말)(재고·가격 원본), 장바구니, 주문, 결제·취소·[대사](README.md#2-용어--이-문서들에-자주-나오는-말), 쿠폰 명령·주문 사건·상품 사건의 [outbox 릴레이](README.md#2-용어--이-문서들에-자주-나오는-말), 내부 읽기 API | 프로필 없음(전부)·`api`·`worker` | 8080 (9080) |
| coupon | 쿠폰 발급·사용(reserve는 HTTP, confirm·release·restore는 Kafka 명령), 선착순 응모·대기열 | 프로필 없음(전부)·`api`·`worker` | 8081 (9081) |
| notification | 주문 사건 수신([inbox](README.md#2-용어--이-문서들에-자주-나오는-말) 중복 제거), 알림 발송·재시도 | 나누지 않음 | 8082 (9082) |
| catalog | 상품 검색·인기 순위(읽기 전용, 결과는 후보·파생 데이터) | 프로필 없음(전부)·`api`·`worker` | 8084 (9084) |
| display | 전시 지면(기획전) 편집(ADMIN)과 고객 조회 | 나누지 않음, 같은 jar를 여러 대 | 8085 (9085) |

관리 포트는 기본적으로 닫혀 있습니다. 지표를 수집하려면 서비스 시작 시 `--management.server.port`를 지정합니다. Prometheus가 관리 포트에서 지표를 읽고 Grafana가 이를 대시보드로 보여 줍니다. [모니터링 실행 방법](../../infra/monitoring/README.md)

실행 단위 10개는 나누지 않는 4개(gateway·user·notification·display)와 나누는 3개(order·coupon·catalog)의 `api`·`worker` 6개를 더한 것입니다. 역할 프로필을 안 주면(기본) 한 프로세스가 둘을 겸해서 로컬에서는 7개로 뜨고, `api` 프로필이면 HTTP만, `worker` 프로필이면 스케줄러·Kafka 소비자만 뜹니다([서버 분리](../../.claude/rules/architecture-edge.md#서버-분리와-내부-호출)).

로컬에서 API와 worker를 나누려면 같은 JAR에 각각 `--spring.profiles.active=local,api`, `--spring.profiles.active=local,worker`를 지정하고 worker의 `--server.port`를 바꿉니다. gateway와 order의 쿠폰 HTTP 클라이언트는 API 인스턴스를 가리킵니다.

각 서비스는 `core`(domain·application), `infra`, `app`(presentation·조립) 세 모듈이고 gateway만 `app`뿐입니다. 서비스끼리 모듈을 공유하지 않습니다([아키텍처 규칙](../../.claude/rules/architecture.md#서비스와-모듈)). `app`을 진입점과 presentation으로 더 나누지 않은 이유는 [ADR 0011](../adr/0011-keep-core-infra-app-with-archunit.md)입니다.

## 3. 통신 — 누가 누구를 동기로 부르나

동기 호출만 적습니다. 토픽 발행·구독과 소비 그룹은 4절입니다.

| 서비스 | 동기로 부르는 곳 | 동기로 받는 곳 |
|---|---|---|
| gateway | 서비스 6개(`gateway.upstream.<서비스>` 주소 하나씩) | 클라이언트 |
| user | – | 클라이언트, 다른 서비스의 JWKS 조회 |
| order | coupon 할인 조회(`GET /internal/v1/coupons/discounts`, 읽기 제한 시간 1초), 쿠폰 예약(`POST /internal/v1/coupons/{id}/reserve`, 3초), 결제 PG | 클라이언트, PG [웹훅](README.md#2-용어--이-문서들에-자주-나오는-말), catalog·display의 `/internal/**`(서비스 토큰) |
| coupon | – | 클라이언트, order의 `/internal/**`(서비스 토큰) |
| notification | user 수신 주소 조회 · 거래 메일 업체(서킷 `message-vendor`) | 클라이언트 |
| catalog | order `/internal/v1/products`·`/internal/v1/products/scan`·`/internal/v1/products/search`·`/internal/v1/product-sales`(서킷 `order-confirm`·`order-ranking`), OpenSearch | 클라이언트 |
| display | order `/internal/v1/display/products`(서킷 `order-display`) | 클라이언트 |

## 4. 토픽 — 5개, 소유는 발행하는 쪽

토픽 소유 = 메시지 형식과 운영을 책임지는 쪽(발행하는 서비스)입니다. 모두 파티션 3(로컬은 서비스별 `KafkaTopicConfig`, 운영은 IaC)이고 복제 수·보존은 [05](05-deployment-aws.md) 3.1에 있으며, 실패한 소비는 [DLT](README.md#2-용어--이-문서들에-자주-나오는-말) `<토픽>.DLT`로 갑니다(catalog 랭킹은 `order-events.catalog-ranking.DLT`). 아래 표에서 토픽별 키와 소비 그룹, 계약 스키마를 확인할 수 있습니다.

| 토픽 | 키 | 소유 → 소비(그룹) | 시험 fixture · 계약 스키마 |
|---|---|---|---|
| `order-events` | `orderId` | order → notification(`notification`), catalog 랭킹(`catalog-ranking`) | [fixture](../../tests/support/src/main/resources/contracts/order-events/v1/) · [스키마](../contracts/schemas/order-events/v1/) |
| `coupon-usage-commands` | `orderId` | order → coupon(`coupon-usage`) | [fixture](../../tests/support/src/main/resources/contracts/coupon-usage-commands/v1/) · [스키마](../contracts/schemas/coupon-usage-commands/v1/) |
| `coupon-usage-results` | `orderId` | coupon → order(`order-coupon-results`) | [fixture](../../tests/support/src/main/resources/contracts/coupon-usage-results/v1/) · [스키마](../contracts/schemas/coupon-usage-results/v1/) |
| `coupon-issue-requests` | `templateId` | coupon → coupon(`coupon-issuer`) | [fixture](../../tests/support/src/main/resources/contracts/coupon-issue-requests/v1/ISSUE_REQUEST.json) · [스키마](../contracts/schemas/coupon-issue-requests/v1/ISSUE_REQUEST.schema.json) |
| `product-events` | `productId` | order → catalog 색인(`catalog-indexer`) | [fixture](../../tests/support/src/main/resources/contracts/product-events/v1/) · [스키마](../contracts/schemas/product-events/v1/) |

토픽마다 왜 있고 어떤 순서로 오가는지는 [03-runtime](03-runtime.md)의 흐름 4개와 5절 「한눈에」 표입니다. 전달·복구 규칙은 [전송 계약](../../.claude/rules/architecture-messaging.md#현재-전송-계약), 병목·유실 판단은 [ADR 0001](../adr/0001-outbox-relay-bottleneck.md)·[0003](../adr/0003-first-come-coupon-loss.md)입니다.

## 5. 저장소 버전과 도구 — 버전의 정본은 시험 이미지

로컬·통합 테스트의 이미지 버전은 [tests/images.properties](../../tests/images.properties), 앱과 클라이언트 버전은 [Gradle 버전 목록](../../gradle/libs.versions.toml)에서 관리합니다. AWS 배포 시 확인해야 할 엔진 호환성과 플러그인은 [배포 초안](05-deployment-aws.md)에 정리했습니다.
