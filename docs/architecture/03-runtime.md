# 03. 런타임: 핵심 흐름 4개

[← 아키텍처 안내](README.md) · [이전: 02 컨테이너](02-containers.md) · [다음: 04 데이터 →](04-data.md)

> **결론:** 돈과 쿠폰이 걸린 흐름은 모두 「먼저 의도를 DB에 커밋 → 밖을 호출(트랜잭션 밖) → 결과를 조건부로 반영」 순서이고, 서비스 사이의 후속 작업은 outbox → Kafka로 나갑니다. 응답을 잃으면 실패가 아니라 **「모름」으로 두고 나중에 맞춥니다.** 네 흐름은 정상 결제, 결제 결과 불명과 대사, 선착순 쿠폰, 상품 변경 → 색인·검색입니다.

**이 문서가 답하는 질문:** 한 요청이 시간 순으로 어느 서비스·저장소를 지나고, 중간에 끊기면 누가 어떻게 맞추나.

모든 클라이언트 요청은 gateway를 지나지만 라우팅만 하므로 그림에서는 생략합니다(요청 제한이 의미 있는 선착순 쿠폰 흐름에만 넣었습니다). `:id`는 경로 변수이고, 그림의 구현 세부(잠금 순서·주기)는 각 그림 아래 목록에 있습니다.

**상태 흐름** — 주문 `PENDING` → `PAYING` → `PAID`(그 밖에 `HOLD`·`CANCELED`·`EXPIRED`), 결제 시도 `RESERVING` → `READY` → `PAYING` → `APPROVED`(그 밖에 `UNKNOWN`·`RELEASING`·`CLOSED`·`CANCELED`·`MANUAL_REVIEW`).

## 1. 주문·결제 — 의도를 먼저 커밋하고 밖을 부른다

```mermaid
%%{init: {"sequence": {"width": 110, "actorMargin": 24, "diagramMarginX": 10, "messageMargin": 28}}}%%
sequenceDiagram
    autonumber
    actor C as 구매자
    participant O as order
    participant CP as coupon
    participant PG as 결제 PG
    participant K as Kafka
    participant N as notification

    C->>O: POST /api/v1/checkouts
    Note over O: 품목·단가·수량을 얼림<br/>(재고·쿠폰은 안 잡음, 유효 30분)
    O->>CP: 할인 계산 (HTTP, 1초, 읽기만)
    CP-->>O: 쓸 수 있는 쿠폰 + 할인액
    O-->>C: 주문서 (쿠폰 목록)
    C->>O: PUT …/coupon
    O->>CP: 할인 계산 (예약 아님)
    O-->>C: 결제 금액
    C->>O: POST …/checkouts/:id/orders (결제하기)
    Note over O: 한 트랜잭션: 주문서 잠금 → 재고 차감<br/>+ PENDING 주문 (checkout_id 유일, 기한 15분)
    O->>CP: reserve (HTTP, 3초)
    CP-->>O: RESERVED + 할인액
    O-->>C: READY (orderId, attemptId, amount)
    C->>PG: 카드 인증 → paymentKey
    C->>O: POST …/payments/confirm
    Note over O: tx1: 금액 대조 → PAYING
    O->>PG: 승인 요청 (트랜잭션 밖)
    PG-->>O: 승인
    Note over O: tx2: 시도 APPROVED · 주문 PAID<br/>+ outbox 기록
    O-->>C: 200 PAID
    O-)K: coupon-usage-commands
    K-)CP: CONFIRM 명령 (멱등)
    CP-)K: coupon-usage-results
    K-)O: 결과를 명령 행에 반영
    O-)K: order-events
    K-)N: 알림 기록 후 발송
    Note over K,N: catalog도 order-events를<br/>소비해 인기 순위 반영
```

- 주문서 id가 멱등키입니다. 결제하기를 다시 받으면 새 주문 없이 같은 `orderId`를 돌려주고 이미 `READY`인 같은 쿠폰의 시도를 재사용합니다. 주문 생성 뒤 결제 준비가 실패해도(쿠폰 거절·쿠폰 서비스 장애) 주문은 남고 응답 본문에 `orderId`가 있으며, 다시 결제하기를 누르거나 `prepare`로 쿠폰을 바꿔 이어갑니다. 금액이 주문서와 다르거나 얼린 단가와 지금 가격이 다르면 409(`CHECKOUT_AMOUNT_MISMATCH`·`CHECKOUT_PRICE_CHANGED`)로 거절하고 클라이언트가 주문서를 다시 만들어 보여 줍니다.
- 쿠폰 서비스가 죽어 있으면 주문서는 쿠폰 없이 나가고(`couponsAvailable=false`) 쿠폰을 고르는 요청만 503입니다.
- 주문은 쿠폰 결과를 기다리지 않습니다. `PAID` 전이와 outbox 기록이 한 트랜잭션입니다.
- 쿠폰 `reserve`만 동기인 이유는 사용자가 결과를 기다려야 하기 때문입니다. 서킷이 열리면 보내지 않고 503입니다.
- 구현 세부: 결제하기의 주문 생성은 주문서 행 → `carts` 행 → SKU를 PK 오름차순으로 잠그고 재고를 조건부 차감합니다. tx1은 주문·시도를 잠가 금액을 대조한 뒤 `PAYING`을 커밋하고, 승인 요청의 멱등키는 `attemptId`입니다. tx2는 `coupon_commands(CONFIRM)`·`order_events` 기록과 장바구니 줄 차감을 같이 커밋합니다. 릴레이 주기는 쿠폰 명령 1초(`orderId` 키)·주문 사건 0.5초이고, 로컬의 카드 인증은 `/dev/toss/authenticate`가 대신합니다.
- 근거: [잠금 순서](../../.claude/rules/architecture.md#도메인-이벤트와-잠금-순서), [쿠폰 명령의 Kafka 전환](../../.claude/rules/architecture-messaging.md#쿠폰-명령의-kafka-전환), [ADR 0001](../adr/0001-outbox-relay-bottleneck.md)·[0005](../adr/0005-outbox-claim-query.md).

## 2. 결제 결과 불명 — 실패로 보지 않고 대사가 맞춘다

```mermaid
%%{init: {"sequence": {"width": 110, "actorMargin": 24, "diagramMarginX": 10, "messageMargin": 28}}}%%
sequenceDiagram
    autonumber
    actor C as 구매자
    participant O as order
    participant PG as 결제 PG
    participant R as 대사 배치

    C->>O: POST …/payments/confirm
    Note over O: PAYING 커밋<br/>(쿠폰 RESERVED, 재고 차감 유지)
    O-xPG: 승인 요청<br/>→ 타임아웃·알 수 없는 오류
    Note over O: 시도 UNKNOWN<br/>(실패로 보지 않음)
    O-->>C: 202 PAYMENT_UNKNOWN
    loop 10초마다, 1분 넘은 PAYING·UNKNOWN 시도
        R->>PG: 조회 (attemptId)
        alt 승인됨
            PG-->>R: 승인
            Note over R,O: 주문 PAID<br/>+ 쿠폰 CONFIRM 기록
        else 기록 없음·판정 불가
            R->>PG: 같은 attemptId로 승인 재전송
        else 최종 거절
            PG-->>R: 거절
            Note over R,O: 주문 PENDING 복귀<br/>+ 쿠폰 RELEASE 기록
        end
    end
    PG-)O: 웹훅 (서명 없음)
    Note over O: 본문을 믿지 않고<br/>PG를 다시 조회해 반영
    Note over R: 30분 넘게 결론이 없으면<br/>MANUAL_REVIEW + ALERT 로그
```

- 서킷이 열려 호출 자체를 안 한 경우는 「모름」과 구분해, 대사가 건드리지 않은 시도만 `READY`·주문 `PENDING`으로 되돌립니다.
- `MANUAL_REVIEW`로 넘어가도 쿠폰은 예약을 유지합니다. 30분은 시도 생성 시각부터 셉니다.
- 한 회차 최대 200건을 차례로 처리하므로 불명 건이 쌓이면 인계가 늦어집니다(측정 결과 없음).
- 근거: [ADR 0002](../adr/0002-payment-result-unknown.md)(재현 시험 목록 포함), 설정 `reconcile-after` 1분·`manual-review-after` 30분은 `services/order/app/src/main/resources/application.yml`.

### 2-1. 상태 두 개 — 응답을 잃으면 주문과 시도가 다르게 멈춘다

주문은 「돈을 받았나」, 결제 시도는 「PG가 뭐라고 했나」를 셉니다. 응답을 잃으면 주문은 `PAYING`에 머물고 시도만 `UNKNOWN`이 됩니다. 만료 배치는 `PENDING` 주문만 만료시키므로, 결과를 모르는 동안 재고는 풀리지 않습니다.

```mermaid
stateDiagram-v2
    direction LR
    state "주문" as order {
        [*] --> PENDING: 결제하기(재고 차감과 같은 트랜잭션)
        PENDING --> PAYING: confirm 시작
        PAYING --> PAID: 승인
        PAYING --> PENDING: 거절·PG에 안 닿음
        PENDING --> EXPIRED: 15분 경과·새 주문이 대체(재고 복원)
        PAID --> HOLD: 쿠폰 확정 처리 불가
        PAID --> CANCELED: 전체 취소
        HOLD --> CANCELED: 남은 승인액 취소(재고 복원)
    }
```

```mermaid
stateDiagram-v2
    direction LR
    state "결제 시도" as attempt {
        [*] --> RESERVING: prepare
        RESERVING --> READY: 쿠폰 예약·금액 확정
        READY --> PAYING: confirm
        PAYING --> APPROVED: 승인
        PAYING --> UNKNOWN: 응답 유실
        UNKNOWN --> APPROVED: 대사·웹훅이 승인 확인
        PAYING --> RELEASING: 거절
        UNKNOWN --> RELEASING: 대사가 최종 거절 확인
        UNKNOWN --> MANUAL_REVIEW: 30분 넘게 판정 불가
        RELEASING --> CLOSED: 쿠폰 해제 결과 도착
        RESERVING --> CLOSED: 쿠폰 예약 거절
    }
```

- `RELEASING`은 쿠폰 해제 명령을 outbox에 기록한 상태이고, coupon이 Kafka로 소비해 결과를 보내야 `CLOSED`가 됩니다(쿠폰이 없으면 바로 `CLOSED`).
- 근거: `services/order/core/.../payment/domain/AttemptStatus.kt`, `ordering/domain/OrderStatus.kt`, 전이 쿼리는 `services/order/infra/.../OrderQueryRepository.kt`.

### 2-2. 승인 뒤 쿠폰 확정이 거절되면 — 이 프로젝트의 보상 흐름

재고는 「결제하기」에서 주문과 함께 줄이므로 「결제는 됐는데 재고가 없다」는 생기지 않습니다(품절이면 PG까지 가지 않음). 승인 뒤에 되돌려야 하는 경우는 쿠폰 확정이 처리 불가로 거절될 때입니다.

```mermaid
%%{init: {"sequence": {"width": 110, "actorMargin": 24, "diagramMarginX": 10, "messageMargin": 28}}}%%
sequenceDiagram
    autonumber
    participant O as order
    participant PG as 결제 PG
    participant K as Kafka
    participant CP as coupon

    Note over O: 결제하기: 재고 차감 + PENDING 주문<br/>(한 트랜잭션, 품절이면 여기서 끝)
    O->>PG: 승인 요청 (트랜잭션 밖)
    PG-->>O: 승인
    Note over O: PAID + 쿠폰 CONFIRM 명령 outbox<br/>(같은 트랜잭션)
    O->>K: CONFIRM
    K->>CP: CONFIRM
    CP-->>K: 처리 불가로 거절
    K-->>O: 거절 결과
    Note over O: 주문 HOLD + ALERT 로그
    O->>PG: 남은 승인액 취소 (같은 멱등키)
    Note over O: CANCELED, 재고 복원,<br/>시도 RELEASING(쿠폰 해제 명령 기록)
    O->>K: RELEASE → coupon이 소비해 해제
```

- 세 갈래를 구별합니다: ① 결제하기 중 품절 → PG까지 안 감 ② 승인 뒤 쿠폰 확정 거절 → 위 보상 ③ 승인 응답 유실 → 보상할 근거가 없으므로 재고·쿠폰 예약을 유지하고 대사(2절).
- 근거: `services/order/core/.../payment/application/ReceiveCouponReplyService.kt`(거절 → `HOLD`), `cancel/application/CancelHeldOrdersService.kt`(취소·재고 복원·해제 기록).

## 3. 선착순 쿠폰 — Redis는 거름망, 최종 판정은 DB

```mermaid
%%{init: {"sequence": {"width": 110, "actorMargin": 24, "diagramMarginX": 10, "messageMargin": 28}}}%%
sequenceDiagram
    autonumber
    actor C as 구매자
    participant GW as gateway
    participant CP as coupon
    participant RD as Redis
    participant DB as coupon_db
    participant K as Kafka

    C->>GW: POST …/queue<br/>(대기열 쿠폰만)
    GW->>CP: 요청 제한 통과
    CP->>RD: 대기열에 합류
    loop 1초마다 입장 배치
        CP->>RD: 입장권 발급<br/>(초당 500명, 유효 60초)
    end
    C->>GW: POST …/entries
    GW->>CP: 요청 제한 통과
    CP->>RD: 응모·입장권·한도를<br/>한 번에 판정 → WON
    CP->>DB: 응모 ACCEPTED 기록
    CP-)K: coupon-issue-requests
    CP-->>C: 202 접수 (발급 완료 아님)
    K-)CP: 소비<br/>(coupon-issuer)
    CP->>DB: 한도 조건부 증가 + 발급
    Note over CP,DB: 성공 ISSUED<br/>한도 초과 REJECTED
    C->>CP: GET …/entries/me
    CP-->>C: PENDING · ISSUED · REJECTED
    Note over CP: 30초마다 재발행 배치<br/>(결과 없는 ACCEPTED를 다시 발행)
```

- 한도와 1인 1장의 최종 판정은 DB입니다. Redis는 거름망이라 틀려도 「덜 팔림」이나 「나중에 거절」로만 나타납니다.
- 대기열 없이 응모하는 쿠폰은 대기열 합류와 입장권 단계를 건너뜁니다. 한 템플릿의 발급 속도는 소비자 하나(파티션 하나)의 속도로 제한됩니다.
- 구현 세부: gateway 요청 제한은 초당 20·버스트 40이고 넘으면 429입니다. Redis 판정은 Lua 스크립트 한 번(원자적)이고, 대기열은 정렬 집합(ZSET)입니다. 발급은 `user_coupons`의 `UNIQUE(issue_key)`가 중복을 막고, 재발행 배치는 잃은 Redis 키를 DB 기준으로 다시 엽니다. 접수 메시지의 키는 `templateId`입니다.
- 근거: [ADR 0003](../adr/0003-first-come-coupon-loss.md)(유실 재현 시험 8개, 부하 수치 없음), 입장 속도는 `services/coupon/app/src/main/resources/application.yml`의 `coupon.first-come`.

### 기획과 화면 설계 검토

2026년 12월 2일 데모는 「쿠폰 받기」 한 번으로 접수와 결과 확인을 진행합니다. 쇼핑 화면에는 발급 안내를 열고, 발급이 확인되면 티켓과 「쿠폰함으로 가기」를 표시합니다. 순번과 조회 응답은 개발 도구의 요청 로그에서 확인합니다.

| 기획에서 정할 것 | 고객에게 보이는 흐름 |
|---|---|
| 대상 고객에게 주는 일반 쿠폰 | 상품 상세나 주문서에서 적용 가능한 혜택, 할인액과 조건을 보여 줍니다. 자동 발급·적용 여부는 쿠폰 정책으로 정합니다. |
| 발급 시 한도가 소진되는 한정 쿠폰 | 오픈 시간과 조건을 보여 주고, 「쿠폰 받기」로 한 번만 요청합니다. 접수 후 발급이 끝나면 쿠폰함에 반영하며, 소진되면 같은 버튼 자리에서 「마감」을 표시합니다. |
| 결제 시 사용 한도가 소진되는 쿠폰 | 미리 받아 둘 수 있는 행사라면 결제 시 소진될 수 있다는 조건을 함께 표시합니다. 실제 할인과 최종 금액은 주문서에서 확인합니다. 이 정책은 현재 선착순 쿠폰 발급 흐름과 별도로 검토합니다. |

전체 한도, 고객당 횟수, 발급 기간, 대기열 사용 여부는 각각 정할 수 있는 정책입니다. 데모의 「선착순 다시 시작」은 입력한 수량으로 대기열을 켠 새 이벤트를 엽니다. 일반 쿠폰은 발급을 끝내고 200으로 답합니다. 선착순 쿠폰은 접수 뒤 발급을 처리하며 브라우저가 `ISSUED`를 확인한 뒤 완료를 표시합니다.

#### 실제 대기 시간을 줄이는 방법

1. **대기열이 없는 행사**에서는 행사 정책을 미리 알 수 있다면 버튼에서 바로 `POST …/entries`를 보낼 수 있습니다. 현재 데모는 보유 쿠폰과 내 접수 상태를 확인하고, 새 신청이면 `POST …/queue`의 `NO_WAITING_ROOM` 응답을 받은 뒤 접수합니다.
2. **대기열이 있는 행사**에서 즉시 입장을 지원하려면 서버가 앞서 기다리는 사람이 있는지, 같은 시간대의 입장 예산이 남아 있는지 Redis에서 한 번에 판정합니다. 둘 다 통과하면 입장권을 발급해 `ADMITTED`를 반환하고, 그 외에는 `WAITING`으로 순서를 배정합니다. 즉시 입장과 기존 배치는 같은 입장 예산을 사용해야 하며, 이미 줄 선 사람의 차례를 보존해야 합니다. 입장권을 받은 뒤에도 쿠폰 발급은 별도 판정을 거칩니다.
3. **화면 복귀와 실패**는 보유 쿠폰과 신청 상태 조회로 처리합니다. 이미 받은 쿠폰 카드에는 쿠폰함 링크가 보입니다. 다시 받기를 누르면 내 접수 상태를 확인하고, 입장 전에 소진되면 소진 안내를 표시합니다.

#### 폴링과 SSE를 판단하는 기준

현재 서버는 1초마다 입장권을 발급합니다. 브라우저는 대기 중 서버의 `pollAfterMs`(1~10초)를 따르고, 접수한 뒤 발급 결과는 0.5초 간격으로 확인합니다. 서버가 입장권을 내줄 때까지의 시간과 다음 조회에서 브라우저가 이를 알아차리기까지의 시간을 따로 측정합니다.

SSE는 서버가 입장 또는 발급 상태가 바뀌는 순간 브라우저에 알리는 방식입니다. 상태가 화면에 늦게 반영되는 시간을 줄일 수 있고, 실제 입장·발급 처리 시간은 각 처리 경로에 달려 있습니다. 운영 시 동시 연결 수와 재연결 시의 상태 복구도 고려해야 합니다. 우선 폴링으로 동작을 유지하고, 대기 없는 경로를 줄인 뒤 측정값으로 SSE 필요성을 판단합니다.

- 측정 구간은 **클릭 → 입장권 발급**, **입장권 발급 → 화면 인지**, **발급 접수 → DB 발급**, **DB 발급 → 화면 완료**로 나눕니다. 단계별 p50·p95와 순번·결과 조회 수를 확인합니다.
- 즉시 입장을 도입할 경우 빈 줄과 입장 예산 소진, 기존 대기자가 있는 상태에서의 신규 요청, 재시도로 입장 예산을 중복 차감하지 않는지를 검증합니다. 화면에서는 버튼 연타, 대기 중 소진, 화면 복귀 후 결과 확인을 검증합니다.
- 참고한 공개 사례로 토스쇼핑은 [상점 쿠폰을 상품 상세나 주문서 진입 시 자동으로 제공](https://shopping-docs.toss.im/shopping-operations/price/seller-coupon)하고, Cloudflare 대기실은 [혼잡할 때 브라우저를 주기적으로 갱신](https://developers.cloudflare.com/waiting-room/about/#user-flow)합니다. [SSE 표준](https://html.spec.whatwg.org/multipage/server-sent-events.html)은 이벤트 전송과 재연결 방식을 정의합니다. 이 사례만으로 업계의 SSE 사용 비율을 판단하기는 어렵습니다.

## 4. 상품 변경 → 색인·검색 — 검색은 후보, 판정은 order

```mermaid
%%{init: {"sequence": {"width": 110, "actorMargin": 24, "diagramMarginX": 10, "messageMargin": 28}}}%%
sequenceDiagram
    autonumber
    actor A as 관리자
    actor C as 구매자
    participant O as order
    participant K as Kafka
    participant CT as catalog
    participant OS as OpenSearch

    A->>O: PATCH /api/v1/products/:id<br/>(ADMIN)
    Note over O: tx: 상품·SKU 변경 (version + 1)<br/>+ product_events 기록
    O-->>A: 200
    O-)K: product-events
    K-)CT: 소비<br/>(catalog-indexer)
    Note over CT: 상품별 최신 version만 반영
    CT->>OS: 색인
    C->>CT: GET /api/v1/catalog/search
    CT->>OS: 후보 조회 (판매중만, 250ms)
    CT->>O: GET /internal/v1/products<br/>(가격·판매 상태 재확인)
    O-->>CT: 현재 가격·상태
    CT-->>C: 결과 (verified = true)
    alt OpenSearch 장애
        CT->>O: GET /internal/v1/products/search
        CT-->>C: 결과 (source = DATABASE)
    end
```

- 재고 변화는 사건이 없습니다. 검색 가격·정렬은 색인 반영 전까지 지연되고, 구매 가능 여부는 order가 읽을 때 계산합니다.
- OpenSearch 장애는 타임아웃·오류·서킷이 열림·별칭 없음 중 하나입니다. 전체 재색인은 ShedLock 임대로 worker 중 하나만 돌고, 소비를 멈추지 않는 대신 모든 worker의 색인 소비자가 스캔 중 받은 변경을 새 인덱스에도 같은 버전으로 쓴 뒤 별칭을 한 번에 바꿉니다([ADR 0010](../adr/0010-reindex-with-multiple-workers.md)). 별칭이 없는 첫 배포에는 기동 뒤 같은 임대로 한 번 만듭니다.
- 구현 세부: 변경은 상품 행 → 모든 SKU를 PK 오름차순으로 잠근 트랜잭션이고, 릴레이는 0.5초 주기·`productId` 키입니다. 색인은 상품별 `version`을 OpenSearch의 external version으로 써서 늦게 온 옛 사건을 버립니다. 쓰기 별칭은 `products`, 검색 별칭은 판매중만 보이는 `products-visible`이고 분석기는 nori입니다.
- 근거: [검색·랭킹의 장애 대응](../../.claude/rules/architecture-messaging.md#검색랭킹의-장애-대응), 검색 설정은 `services/catalog/app/src/main/resources/application.yml`.

## 5. 한눈에 — 네 흐름의 누가·언제·어디·왜

| 흐름 | 누가 | 언제(트리거·주기) | 어디(코드) | 왜 |
|---|---|---|---|---|
| 1 주문·결제 | 구매자 → order → coupon·PG → Kafka → coupon·notification·catalog | 결제 요청마다. 릴레이 1초(쿠폰 명령)·0.5초(주문 사건) | `services/order/core/.../payment/application/ConfirmPaymentService.kt`, `PaymentResultHandler.kt` | 돈과 쿠폰이 어긋나지 않게 |
| 2 결과 불명·대사 | order 대사 배치, PG 웹훅 | 10초마다(1분 지난 시도), 웹훅 도착 시 | `services/order/core/.../reconciliation/application/ReconcilePaymentsService.kt` | 응답을 잃어도 돈·쿠폰이 풀리지 않게 |
| 3 선착순 쿠폰 | 구매자 → coupon → Redis·DB·Kafka | 이벤트 시작 직후 몰림, 입장 1초·재발행 30초 | `services/coupon/core/.../firstcome/application/EnterFirstComeService.kt`, `IssueFirstComeService.kt` | 몰려도 한도·1인 1장이 깨지지 않게 |
| 4 상품 → 색인·검색 | 관리자 → order → catalog | 상품 변경마다, 검색 요청마다 | `services/catalog/core/.../search/application/SearchProductsService.kt`, `indexing/application/IndexProductEventsService.kt` | 검색은 후보, 가격·재고 판정은 order DB |

## 6. 여기 없는 흐름 — 정본은 규칙과 코드

| 흐름 | 규칙(정본) | 코드 |
|---|---|---|
| 인기 순위·전시 조회 | [현재 전송 계약](../../.claude/rules/architecture-messaging.md#현재-전송-계약)의 「인기 순위」 행, [전시 읽기의 장애 대응](../../.claude/rules/architecture-messaging.md#전시-읽기의-장애-대응) | `services/catalog/core/.../ranking/application/ApplyOrderEventService.kt`·`GetPopularProductsService.kt`, `services/display/core/.../viewing/application/GetExhibitionService.kt` |
| 취소·복원 | [쿠폰 명령의 Kafka 전환](../../.claude/rules/architecture-messaging.md#쿠폰-명령의-kafka-전환)(`RESTORE`), [잠금 순서](../../.claude/rules/architecture.md#도메인-이벤트와-잠금-순서)의 `CancelOrderService` 행 | `services/order/core/.../cancel/application/CancelOrderService.kt`, `services/coupon/core/.../usage/application/RestoreUsageService.kt` |
| 주문 만료 | [잠금 순서](../../.claude/rules/architecture.md#도메인-이벤트와-잠금-순서)의 `OrderExpiryHandler` 행 | `services/order/core/.../ordering/application/ExpireUnpaidOrdersService.kt`, `OrderExpiryHandler.kt` |
