# 03. 런타임: 핵심 흐름 4개

[← 아키텍처 안내](README.md) · [서비스 간 호출과 이벤트](02-containers.md) · [다음: 04 데이터 →](04-data.md)

주문·결제, 승인 복구, 선착순 쿠폰, 검색 색인이 서비스와 저장소를 거치는 순서를 보여 줍니다. 고객 요청은 모두 gateway를 지납니다. 그림에서 gateway를 표시한 곳은 요청 제한을 다루는 선착순 쿠폰 흐름뿐입니다.

## 1. 주문·결제 — 의도를 먼저 커밋하고 밖을 부른다

DB가 생략된 그림에서는 DB에 쓰는 서비스의 생명선에 트랜잭션을 띠로 표시합니다. 정상 흐름에서는 띠가 끝날 때 그동안의 DB 변경을 함께 커밋합니다. PG 승인은 트랜잭션을 끝낸 뒤 요청합니다. 주문을 잠근 채 실행하는 PG 취소는 트랜잭션이 열린 동안 호출합니다.

```mermaid
%%{init: {"sequence": {"width": 110, "actorMargin": 24, "diagramMarginX": 10, "messageMargin": 28}}}%%
sequenceDiagram
    autonumber
    actor C as 구매자
    participant O as order
    participant CP as coupon
    participant PG as 결제 PG
    participant K@{ "type": "queue" } as Kafka
    participant N as notification

    C->>O: POST /api/v1/checkouts
    activate O
    Note over O: DB 트랜잭션 · 주문서 저장
    O->>O: 주문서 OPEN + 선택한 품목·단가·수량
    deactivate O
    O->>CP: 할인 계산 (HTTP, 1초, 읽기만)
    CP-->>O: 쓸 수 있는 쿠폰 + 할인액
    O-->>C: 주문서 (쿠폰 목록)
    C->>O: PUT …/coupon
    O->>CP: 할인 계산 (예약 아님)
    O-->>C: 결제 금액
    C->>O: POST …/checkouts/:id/orders (결제하기)
    activate O
    Note over O: DB 트랜잭션 · 주문 생성
    O->>O: 주문서·SKU 잠금 → 재고 차감 + 주문 PENDING + 주문서 ORDERED
    deactivate O
    activate O
    Note over O: DB 트랜잭션 · 준비 시작
    O->>O: 시도 RESERVING 삽입
    deactivate O
    opt 쿠폰을 선택한 경우
        O->>CP: reserve (HTTP, 3초)
        CP-->>O: RESERVED + 할인액
    end
    activate O
    Note over O: DB 트랜잭션 · 준비 완료
    O->>O: 시도 READY + 확정 금액
    deactivate O
    O-->>C: READY (orderId, attemptId, amount)
    C->>PG: 카드 인증 → paymentKey
    C->>O: POST …/payments/confirm
    activate O
    Note over O: DB 트랜잭션 · 승인 시작
    O->>O: 금액 대조 → 주문·시도 PAYING
    deactivate O
    O->>PG: 승인 요청 (트랜잭션 밖)
    PG-->>O: 승인
    activate O
    Note over O: DB 트랜잭션 · 승인 반영
    O->>O: 시도 APPROVED + 주문 PAID + 장바구니 차감 + outbox
    deactivate O
    par 결제 응답
        O-->>C: 200 PAID
    and 주문 이벤트
        Note over O: 커밋 직후 비동기 발행 시작<br/>재시도는 같은 릴레이에서 폴링
        O-)K: order-events<br/>ORDER_PAID 발행
        K-)N: 알림 기록 후 발송
    and 쿠폰 사용 확정이 필요한 경우
        Note over O: 커밋 직후 같은 방식으로 릴레이 실행 요청
        O-)K: coupon-usage-commands<br/>CONFIRM 발행
        K-)CP: CONFIRM 명령 전달
        activate CP
        CP->>CP: 쿠폰 사용 확정과 결과 저장
        deactivate CP
        CP-)K: coupon-usage-results<br/>확정 결과 발행
        K-)O: 주문 결과 소비자가 수신
    end
    Note over K,N: catalog도 order-events를<br/>소비해 인기 순위 반영
```

- **금액·재고 확인.** 주문서의 결제 예정 금액과 요청 금액이 다르거나 SKU 가격이 달라지면 409(`CHECKOUT_AMOUNT_MISMATCH`·`CHECKOUT_PRICE_CHANGED`)를 반환합니다. 재고가 부족해도 주문 생성 단계에서 멈춥니다.
- **재시도.** 같은 주문서로 결제하기를 다시 눌러도 `orderId`는 같습니다. 쿠폰 예약이 거절되면 주문과 재고는 유지한 채 그 결제 시도를 닫습니다. 예약 응답을 잃으면 예약이 남았을 가능성에 대비해 그 시도의 `RELEASE`를 기록합니다. 고객은 응답의 `orderId`로 기한 안에 결제를 다시 준비할 수 있습니다. 같은 쿠폰으로 이미 `READY`인 시도는 재사용합니다.
- **쿠폰 서비스 장애.** 할인 조회에 실패해도 주문서는 열리고 `couponsAvailable=false`가 표시됩니다. 쿠폰을 선택할 수 없는 동안 선택 요청에는 503을 반환합니다.
- **승인과 후속 처리.** order는 주문과 결제 시도를 `PAYING`으로 커밋한 뒤 `attemptId`를 멱등키로 PG에 승인을 요청합니다. 주문 이행 기한 안에 승인을 반영하면 주문을 `PAID`로 바꾸고, 장바구니 수량 차감과 outbox 기록을 함께 커밋합니다. 구매자가 쿠폰을 썼다면 이후 coupon이 `CONFIRM`을 처리합니다. 로컬 카드 인증 경로는 `/dev/toss/authenticate`입니다.
- **주문 이벤트 발행.** 커밋이 끝나면 요청을 처리한 인스턴스에서 릴레이를 비동기로 깨웁니다. 요청은 Kafka 확인을 기다리지 않습니다. 같은 인스턴스에서 릴레이가 실행 중에 신호가 들어오면 묶어서 DB를 한 번 더 조회합니다. 놓친 신호와 재시도 대상은 같은 릴레이가 주기적으로 조회합니다(`commerce.order-events-poll-delay`, 기본 2초). 두 진입점 모두 같은 주문의 앞 사건이 발행됐는지 확인하고, 행을 임대한 뒤 한 번에 최대 50건을 보냅니다.
- **복구 조회 2초.** 첫 실패를 DB에 기록하면 1초 뒤 재시도할 수 있습니다. 릴레이가 밀리지 않을 때 2초 주기는 재시도 가능 시각부터 다음 조회까지 약 0~2초를 더합니다. 0.5초 주기와 비교하면 한가한 인스턴스에서 정기 조회 회차가 초당 2회에서 0.5회로 줄어듭니다. 조회가 밀리거나 이전 회차가 길어지면 이보다 오래 걸릴 수 있습니다.
- **쿠폰 사용 명령 발행.** 주문과 함께 명령을 커밋한 뒤 같은 인스턴스에서 쿠폰 명령 릴레이를 비동기로 깨웁니다. 놓친 신호, 발행 실패, 업무 결과 기한을 넘긴 명령은 같은 릴레이가 다시 조회합니다(`commerce.coupon-commands-poll-delay`, 기본 2초). 결과가 늦으면 쿠폰 확정·해제·복원이 지연되므로 복구 간격을 짧게 두되, 이전 1초 주기보다 한가한 인스턴스의 정기 조회 횟수를 절반으로 줄였습니다. 밀린 작업이 없으면 재시도 가능 시각부터 다음 조회까지 약 0~2초가 추가됩니다. 업무 결과를 기다리는 기한은 최소 30초입니다.
- **릴레이 임대 30초.** 작업을 맡은 프로세스가 종료되거나 결과를 기록하지 못하면 임대가 끝나야 다른 워커가 회수할 수 있습니다. 주문·상품 사건은 전송 시작 기한 5초, 마지막 `send()`의 최대 대기 3초, 배치 ACK 대기 5초를 더하면 Kafka 구간에 최대 약 13초를 쓸 수 있습니다. 여기에 DB 기록과 스케줄링 여유가 필요합니다. 임대(`commerce.relay-lease`)는 상품 이벤트와 쿠폰 명령도 함께 쓰므로 값을 줄일 때 세 경로의 처리 시간을 확인합니다.
- 근거: [잠금 순서](../../.claude/rules/architecture.md#도메인-이벤트와-잠금-순서), [쿠폰 명령의 Kafka 전환](../../.claude/rules/architecture-messaging.md#쿠폰-명령의-kafka-전환), [ADR 0001](../adr/0001-outbox-relay-bottleneck.md)·[0005](../adr/0005-outbox-claim-query.md).

## 2. 결제 결과 불명 — 주문 만료와 승인 결과 확인

```mermaid
%%{init: {"sequence": {"width": 110, "actorMargin": 24, "diagramMarginX": 10, "messageMargin": 28}}}%%
sequenceDiagram
    autonumber
    actor C as 구매자
    participant O as order
    participant PG as 결제 PG
    participant R as 승인 복구 배치

    C->>O: POST …/payments/confirm
    activate O
    Note over O: DB 트랜잭션 · 승인 시작
    O->>O: 주문·시도 PAYING
    deactivate O
    O->>PG: 결제 승인 요청
    PG--xO: 승인 응답 타임아웃
    activate O
    Note over O: DB 트랜잭션 · 응답 유실 기록
    O->>O: 시도 UNKNOWN · 주문 PAYING 유지
    deactivate O
    O-->>C: 202 PAYMENT_UNKNOWN
    loop 실행 종료 10초 뒤 재개, PAYING 90초·UNKNOWN 60초 이상
        R->>R: 상태·갱신 시각이 그대로인 시도만 선점
        R->>PG: paymentKey로 조회
        Note over R,PG: 응답의 orderId와 우리 attemptId 대조
        alt 주문 이행 기한 내 전액 승인 · 취소 없음
            PG-->>R: 승인액과 잔액 일치
            activate R
            Note over R: DB 트랜잭션 · 조회한 승인 반영
            R->>R: 주문 PAID + 승인 결과 + outbox 기록
            deactivate R
        else 조회 404 NOT_FOUND_PAYMENT 또는 승인 전
            R->>R: 활성 시도와 주문 기한, 시도 생성 후 10분 미만 확인
            opt 모든 조건 충족
                R->>PG: 같은 attemptId로 승인 재전송
            end
        else 조회 실패 또는 재전송 기한 경과
            Note over R: 재전송 없이 다음 조회 대기
        else 금액 불일치 또는 취소 이력
            Note over R,O: 주문은 PAYING 유지<br/>최근 거래 점검에서<br/>불일치 기록
        else 최종 거절
            PG-->>R: 거절
            activate R
            Note over R: DB 트랜잭션 · 거절 반영
            R->>R: 주문 PENDING + 쿠폰 RELEASE 명령 기록
            deactivate R
        end
    end
    PG-)O: 웹훅 (서명 미검증)
    Note over O: 본문을 믿지 않고<br/>PG를 다시 조회해 반영
```

- 서킷이 열려 호출 자체를 안 한 경우는 「모름」과 구분해, 승인 복구가 건드리지 않은 시도만 `READY`·주문 `PENDING`으로 되돌립니다.
- 기본 30분의 주문 이행 기한은 주문을 생성하고 재고를 확보할 때부터 셉니다. 만료 배치와 승인 반영 모두 주문 행을 잠근 뒤 같은 기한을 확인합니다. 진행 중이던 승인 호출의 결과가 기한 뒤에 도착하면 승인 API는 `409 ORDER_EXPIRED`를 반환합니다. [기한의 기준과 검증](../adr/0002-payment-result-unknown.md)

```mermaid
%%{init: {"sequence": {"width": 108, "actorMargin": 28, "diagramMarginX": 10}}}%%
sequenceDiagram
    participant O as 주문 만료 처리
    participant DB as Order DB
    participant K as Kafka
    participant CP as coupon
    participant R as 결제 복구
    participant PG as 결제 PG

    activate DB
    Note over DB: 주문 행 잠금
    O->>DB: 주문 EXPIRED, 재고 반환, 쿠폰 해제 및 결제 확인 작업 기록
    deactivate DB
    par 쿠폰을 사용한 경우
        O-)K: coupon-usage-commands · RELEASE
        K-)CP: 쿠폰 해제 명령 전달
        CP-)K: coupon-usage-results · 해제 결과
        K-)O: 해제 결과 기록
    and 결제 상태 확인
        R->>PG: 종료된 주문의 승인 결과 조회
        PG-->>R: 승인 확인
        activate DB
        R->>DB: 취소 의도와 멱등키 저장
        deactivate DB
        R->>PG: 늦은 승인 취소 요청
        PG--xR: 취소 응답 유실
        R->>PG: PG 결제 상태와 잔액 조회
        activate DB
        R->>DB: 취소 완료 기록
        deactivate DB
    end
```

쿠폰 해제는 릴레이가 보내며 전송이나 업무 결과를 놓치면 같은 명령을 재전송합니다. 결제 복구는 쿠폰 응답과 별도로 진행합니다. 늦은 승인에서는 `ORDER_PAID`나 쿠폰 `CONFIRM`을 발행하지 않습니다.

### 2-1. 상태 두 개 — 응답을 잃으면 주문과 시도가 다르게 멈춘다

주문 상태는 구매 진행 상황을, 결제 시도 상태는 개별 승인 요청의 처리 상태를 나타냅니다. 승인 응답을 받지 못하면 주문은 이행 기한까지 `PAYING`에 머물 수 있고 시도는 `UNKNOWN`이 됩니다. 기한이 지나면 주문과 재고를 정리하고 결제 결과 확인은 별도로 이어 갑니다.

```mermaid
stateDiagram-v2
    direction LR
    state "주문" as order {
        [*] --> PENDING: 결제하기(재고 차감과 같은 트랜잭션)
        PENDING --> PAYING: confirm 시작
        PAYING --> PAID: 이행 기한 내 승인 반영
        PAYING --> PENDING: 거절·PG에 안 닿음
        PAYING --> EXPIRED: 이행 기한 경과 및 재고 반환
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
        UNKNOWN --> APPROVED: 승인 복구·최근 거래 점검·웹훅이 승인 확인
        PAYING --> RELEASING: 거절
        UNKNOWN --> RELEASING: 승인 복구가 최종 거절 확인
        RELEASING --> CLOSED: 쿠폰 해제 결과 도착
        RESERVING --> CLOSED: 쿠폰 예약 거절
    }
```

- `RELEASING`은 쿠폰 해제 명령을 outbox에 기록한 상태이고, coupon이 Kafka로 소비해 결과를 보내야 `CLOSED`가 됩니다(쿠폰이 없으면 바로 `CLOSED`).

### 2-2. 승인 뒤 쿠폰 확정이 거절되면 — 이 프로젝트의 보상 흐름

재고는 「결제하기」에서 주문과 함께 줄이므로 「결제는 됐는데 재고가 없다」는 생기지 않습니다(품절이면 PG까지 가지 않음). 승인 뒤에 되돌려야 하는 경우는 쿠폰 확정이 처리 불가로 거절될 때입니다.

```mermaid
%%{init: {"sequence": {"width": 110, "actorMargin": 24, "diagramMarginX": 10, "messageMargin": 28}}}%%
sequenceDiagram
    autonumber
    participant O as order
    participant PG as 결제 PG
    participant K@{ "type": "queue" } as Kafka
    participant CP as coupon

    activate O
    Note over O: DB 트랜잭션 · 주문 생성
    O->>O: 재고 차감 + 주문 PENDING + 주문서 ORDERED
    deactivate O
    O->>PG: 승인 요청 (트랜잭션 밖)
    PG-->>O: 승인
    activate O
    Note over O: DB 트랜잭션 · 승인 반영
    O->>O: PAID + 쿠폰 CONFIRM 명령 outbox
    deactivate O
    O-)K: coupon-usage-commands<br/>릴레이가 CONFIRM 발행
    K-)CP: CONFIRM 전달
    activate CP
    CP->>CP: 확정 거절과 명령 결과 저장
    deactivate CP
    CP-)K: coupon-usage-results<br/>UNPROCESSABLE
    K-)O: 주문 결과 소비자가 수신
    activate O
    Note over O: DB 트랜잭션 · 확정 거절 반영
    O->>O: 주문 HOLD + 명령 결과 저장
    deactivate O
    activate O
    Note over O: DB 트랜잭션 · 보류 주문 취소 요청 기록
    O->>O: 주문 잠금 · 취소 멱등키와 요청 저장
    deactivate O
    activate O
    Note over O: DB 트랜잭션 · 보류 주문 취소 실행과 반영
    O->>O: 주문 다시 잠금
    O->>PG: 남은 승인액 취소 (저장한 멱등키)
    PG-->>O: 취소 확인
    O->>O: CANCELED + 재고 복원 + 쿠폰 해제 명령 기록
    deactivate O
    O-)K: coupon-usage-commands<br/>릴레이가 RELEASE 발행
    K-)CP: RELEASE 전달
    activate CP
    CP->>CP: 사용 예약 해제 및 결과 저장
    deactivate CP
    CP-)K: coupon-usage-results<br/>DONE · RELEASED
    K-)O: 해제 결과 수신
```

- 결제하기에서 품절이면 PG를 호출하지 않습니다. 결제 완료 뒤 쿠폰 확정이 거절되면 이 절의 보상 흐름을 따릅니다. 승인 응답을 잃으면 주문 이행 기한까지 예약을 유지하며 승인 결과를 확인합니다. [결제 결과 불명](#2-결제-결과-불명--주문-만료와-승인-결과-확인)

## 3. 선착순 쿠폰 — Redis는 거름망, 최종 판정은 DB

```mermaid
%%{init: {"sequence": {"width": 110, "actorMargin": 24, "diagramMarginX": 10, "messageMargin": 28}}}%%
sequenceDiagram
    autonumber
    actor C as 구매자
    participant GW as gateway
    participant CP as coupon API
    participant RD as Valkey
    participant K@{ "type": "queue" } as Kafka
    participant W as coupon 워커
    participant DB as coupon_db

    C->>GW: GET …/entries/availability
    GW->>CP: 행사 자리 조회
    CP->>RD: 행사 한도와 접수 수 조회
    CP-->>C: 조회 시점에 남은 접수 자리

    C->>GW: POST …/entries
    GW->>CP: 요청 제한 통과
    CP->>RD: 자리 확보 + Stream에 발급 요청 기록 (Lua)
    CP-)K: coupon-issue-requests 즉시 발행
    alt Kafka ACK 확인
        K-->>CP: 발행 ACK
        CP->>RD: Stream 항목 삭제 시도 (XDEL)
        CP-->>C: 202 접수
    else Kafka ACK 미확인
        CP-->>C: 503 ACCEPT_UNAVAILABLE
        W->>RD: 오래 남은 Stream 요청을 읽음
        W-)K: 같은 발급 요청을 다시 발행
        K-->>W: 발행 ACK
        W->>RD: Stream 항목 삭제 (XDEL)
    end
    K-)W: 발급 요청 소비<br/>(coupon-issuer)
    activate DB
    Note over W,DB: 트랜잭션 하나로 같은 행사 요청 최대 50건 판정
    alt 발급 여유 있음
        W->>DB: 발급 수 증가 + 쿠폰 생성 + 결과 ISSUED
    else 한도 소진
        W->>DB: 결과 REJECTED
    end
    deactivate DB
    W->>RD: MySQL 커밋 뒤 최종 결과 반영
    W-->>K: 처리한 오프셋 커밋
    C->>CP: GET …/entries/me
    CP->>RD: 내 발급 결과 조회
    CP-->>C: NONE · ISSUED · REJECTED
```

- 한도와 1인 1장의 최종 판정은 MySQL입니다. Valkey의 접수 기록이 과거로 돌아가 추가 요청을 받아도 MySQL에서 발급을 한도로 제한합니다.
- 행사 화면은 Valkey의 남은 접수 자리를 읽습니다. 행사 키가 없어지면 접수가 닫힌 것으로 보고, 데모에서 해당 카드를 숨깁니다. 조회와 신청 사이 수량은 바뀔 수 있어서 신청할 때 다시 판정합니다.
- 행사 화면은 내 발급 결과를 Valkey에서만 조회합니다. 캐시에 결과가 없으면 `NONE`을 반환합니다. 내 쿠폰함의 보유 쿠폰은 MySQL에서 조회합니다.
- 한 행사의 요청은 한 파티션에서 소비합니다. 워커는 받아 온 요청을 배치로 모아 MySQL 커밋 횟수를 줄입니다. 배치가 찰 때까지 기다리지 않습니다.
- gateway 요청 제한은 초당 20·버스트 40이고 넘으면 429입니다. 접수 요청과 복구 워커는 모두 `templateId`를 키로 발행합니다. `user_coupons`의 `UNIQUE(issue_key)`가 중복 발급을 막습니다.
- API가 자리 확보 직후 중단돼도 Stream에 남은 요청은 복구 워커가 다시 보낼 수 있습니다. 기록된 지 10초가 지난 항목을 5초 고정 지연으로 조회합니다. ACK 뒤 삭제에 실패하면 재발행될 수 있습니다. 세부 기준은 [ADR 0003](../adr/0003-first-come-coupon-loss.md)에 있습니다.

### 기획과 화면 설계 검토

2026년 12월 2일 데모는 「쿠폰 받기」 한 번으로 접수와 결과 확인을 진행합니다. 쇼핑 화면에는 발급 안내를 열고, 발급이 확인되면 티켓과 「쿠폰함으로 가기」를 표시합니다. 접수와 결과 조회 응답은 개발 도구의 요청 로그에서 확인합니다.

| 기획에서 정할 것 | 고객에게 보이는 흐름 |
|---|---|
| 대상 고객에게 주는 일반 쿠폰 | 상품 상세나 주문서에서 적용 가능한 혜택, 할인액과 조건을 보여 줍니다. 자동 발급·적용 여부는 쿠폰 정책으로 정합니다. |
| 발급 시 한도가 소진되는 한정 쿠폰 | 오픈 시간과 조건을 보여 주고, 「쿠폰 받기」로 한 번만 요청합니다. 접수 후 발급이 끝나면 쿠폰함에 반영하며, 소진되면 같은 버튼 자리에서 「마감」을 표시합니다. |
| 결제 시 사용 한도가 소진되는 쿠폰 | 미리 받아 둘 수 있는 행사라면 결제 시 소진될 수 있다는 조건을 함께 표시합니다. 실제 할인과 최종 금액은 주문서에서 확인합니다. 이 정책은 현재 선착순 쿠폰 발급 흐름과 별도로 검토합니다. |

일반 쿠폰은 발급을 끝내고 200으로 답합니다. 선착순 쿠폰의 브라우저는 202 또는 503(`ACCEPT_UNAVAILABLE`, `GATE_UNAVAILABLE`)을 받으면 200~500ms 사이에 첫 발급 결과를 조회합니다. `NONE`일 때만 재조회 대기를 500ms부터 두 배씩 늘립니다. 최대 250ms의 지터를 더하고 재조회 간격은 5초를 넘기지 않습니다. 최종 결과를 받거나 약 30초가 지나면 자동 조회를 끝냅니다. 응모가 확인되지 않은 상태에서 다시 신청하면 기존 결과를 먼저 조회합니다.

## 4. 상품 변경 → 색인·검색 — 검색은 후보, 판정은 order

```mermaid
%%{init: {"sequence": {"width": 110, "actorMargin": 24, "diagramMarginX": 10, "messageMargin": 28}}}%%
sequenceDiagram
    autonumber
    actor A as 관리자
    actor C as 구매자
    participant O as order
    participant K@{ "type": "queue" } as Kafka
    participant CT as catalog
    participant OS as OpenSearch

    A->>O: PATCH /api/v1/products/:id<br/>(ADMIN)
    activate O
    Note over O: DB 트랜잭션 · 상품 변경
    O->>O: 상품·SKU 변경 + 버전 증가 + product_outbox_events 기록
    deactivate O
    O-->>A: 200
    Note over O: 커밋 직후 상품 릴레이 실행 요청<br/>누락·재시도는 기본 5초 간격으로 조회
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
- OpenSearch 장애는 타임아웃·오류·서킷이 열림·별칭 없음 중 하나입니다. 전체 재색인은 ShedLock 임대로 worker 중 하나만 돌고, 소비를 멈추지 않는 대신 모든 worker의 색인 소비자가 스캔 중 받은 변경을 새 인덱스에도 같은 버전으로 쓴 뒤 별칭을 한 번에 바꿉니다([ADR 0010](../adr/0010-reindex-with-multiple-workers.md)). 별칭이 없는 첫 배포에는 기동 뒤 같은 임대로 첫 인덱스를 만듭니다. 이중 쓰기 전파는 기다리지 않습니다. 스캔을 마치고 별칭을 연결하면 소비자가 그동안 대기한 변경을 반영합니다.
- 상품 행과 모든 SKU를 PK 오름차순으로 잠그고 변경과 이벤트를 함께 커밋합니다. 커밋 직후 비동기로 깨운 상품 릴레이가 `productId` 키로 발행하고, 같은 릴레이가 놓친 신호와 재시도를 조회합니다(`commerce.product-events-poll-delay`, 기본 5초). 검색은 색인과 원본 확인을 거치므로 일시적인 색인 지연을 허용합니다. 한가한 인스턴스에서 이전 0.5초 주기의 정기 조회 횟수를 10분의 1로 줄이는 대신, 발행 가능 시각부터 다음 복구 조회까지 약 0~5초가 추가될 수 있습니다.
- 색인은 상품별 `version`을 OpenSearch의 external version으로 써서 늦게 온 옛 사건을 버립니다. 쓰기 별칭은 `products`, 검색 별칭은 판매중만 보이는 `products-visible`이고 분석기는 nori입니다.
- 근거: [검색·랭킹의 장애 대응](../../.claude/rules/architecture-messaging.md#검색랭킹의-장애-대응), 검색 설정은 `services/catalog/boot/src/main/resources/application.yml`.

## 5. 흐름별 참여 서비스와 실행 시점

| 흐름 | 누가 | 언제(트리거·주기) | 왜 |
|---|---|---|---|
| 1 주문·결제 | 구매자 → order → coupon·PG → Kafka → coupon·notification·catalog | 주문 이벤트·쿠폰 사용 명령은 커밋 직후 릴레이를 깨우고, 복구 조회는 각각 기본 2초 | 돈과 쿠폰이 어긋나지 않게 |
| 2 결과 불명·승인 복구 | order 만료·승인 복구 배치, PG 웹훅 | 주기적 재확인, 주문 이행 기한 도달, 웹훅 도착 시 | 주문 이행 여부를 정하고 끝까지 결제 결과를 확인 |
| 3 선착순 쿠폰 | 구매자 → coupon → Redis·DB·Kafka | 이벤트 시작 직후 접수, Kafka ACK 뒤 202 | 몰려도 한도·1인 1장이 깨지지 않게 |
| 4 상품 → 색인·검색 | 관리자 → order → catalog | 상품 변경 커밋 직후 릴레이 실행 요청, 복구 조회 기본 5초 | 검색은 후보, 가격·재고 판정은 order DB |

## 6. 관련 흐름과 설계 규칙

| 흐름 | 규칙(정본) |
|---|---|
| 인기 순위·전시 조회 | [현재 전송 계약](../../.claude/rules/architecture-messaging.md#현재-전송-계약)의 「인기 순위」 행, [전시 읽기의 장애 대응](../../.claude/rules/architecture-messaging.md#전시-읽기의-장애-대응) |
| 취소·복원 | [쿠폰 명령의 Kafka 전환](../../.claude/rules/architecture-messaging.md#쿠폰-명령의-kafka-전환)(`RESTORE`), [잠금 순서](../../.claude/rules/architecture.md#도메인-이벤트와-잠금-순서)의 `CancelOrderService` 행 |
| 주문 만료 | [잠금 순서](../../.claude/rules/architecture.md#도메인-이벤트와-잠금-순서)의 `OrderExpiryHandler` 행 |
