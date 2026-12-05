# 03. 런타임: 핵심 흐름 4개

[← 아키텍처 안내](README.md) · [이전: 02 컨테이너](02-containers.md) · [다음: 04 데이터 →](04-data.md)

주문·결제, 승인 결과 대사, 선착순 쿠폰, 검색 색인이 서비스와 저장소를 거치는 순서를 보여 줍니다. 고객 요청은 모두 gateway를 지납니다. 그림에서 gateway를 표시한 곳은 요청 제한을 다루는 선착순 쿠폰 흐름뿐입니다.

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
- **재시도.** 같은 주문서로 결제하기를 다시 눌러도 `orderId`는 같습니다. 주문 생성 후 쿠폰 예약에 실패하면 응답의 `orderId`로 결제 준비를 다시 할 수 있습니다. 이미 같은 쿠폰으로 `READY` 상태인 시도가 있으면 재사용합니다.
- **쿠폰 서비스 장애.** 할인 조회에 실패해도 주문서는 열리고 `couponsAvailable=false`가 표시됩니다. 쿠폰을 선택할 수 없는 동안 선택 요청에는 503을 반환합니다.
- **승인과 후속 처리.** order는 주문과 결제 시도를 `PAYING`으로 커밋한 뒤 `attemptId`를 멱등키로 PG에 승인을 요청합니다. 승인되면 주문을 `PAID`로 바꾸고, 장바구니 수량 차감과 outbox 기록을 함께 커밋합니다. 구매자가 쿠폰을 썼다면 이후 coupon이 `CONFIRM`을 처리합니다. 로컬 카드 인증 경로는 `/dev/toss/authenticate`입니다.
- **주문 이벤트 발행.** 커밋이 끝나면 요청을 처리한 인스턴스에서 릴레이를 비동기로 깨웁니다. 요청은 Kafka 확인을 기다리지 않습니다. 같은 인스턴스에서 릴레이가 실행 중에 신호가 들어오면 묶어서 DB를 한 번 더 조회합니다. 놓친 신호와 재시도 대상은 같은 릴레이가 주기적으로 조회합니다(`commerce.order-events-poll-delay`, 기본 2초). 두 진입점 모두 같은 주문의 앞 사건이 발행됐는지 확인하고, 행을 임대한 뒤 한 번에 최대 50건을 보냅니다.
- **복구 조회 2초.** 첫 실패를 DB에 기록하면 1초 뒤 재시도할 수 있습니다. 릴레이가 밀리지 않을 때 2초 주기는 재시도 가능 시각부터 다음 조회까지 약 0~2초를 더합니다. 0.5초 주기와 비교하면 한가한 인스턴스에서 정기 조회 회차가 초당 2회에서 0.5회로 줄어듭니다. 조회가 밀리거나 이전 회차가 길어지면 이보다 오래 걸릴 수 있습니다.
- **쿠폰 사용 명령 발행.** 주문과 함께 명령을 커밋한 뒤 같은 인스턴스에서 쿠폰 명령 릴레이를 비동기로 깨웁니다. 놓친 신호, 발행 실패, 업무 결과 기한을 넘긴 명령은 같은 릴레이가 다시 조회합니다(`commerce.coupon-commands-poll-delay`, 기본 2초). 결과가 늦으면 쿠폰 확정·해제·복원이 지연되므로 복구 간격을 짧게 두되, 이전 1초 주기보다 한가한 인스턴스의 정기 조회 횟수를 절반으로 줄였습니다. 밀린 작업이 없으면 재시도 가능 시각부터 다음 조회까지 약 0~2초가 추가됩니다. 업무 결과를 기다리는 기한은 최소 30초입니다.
- **릴레이 임대 30초.** 작업을 맡은 프로세스가 종료되거나 결과를 기록하지 못하면 임대가 끝나야 다른 워커가 회수할 수 있습니다. 주문·상품 사건은 전송 시작 기한 5초, 마지막 `send()`의 최대 대기 3초, 배치 ACK 대기 5초를 더하면 Kafka 구간에 최대 약 13초를 쓸 수 있습니다. 여기에 DB 기록과 스케줄링 여유가 필요합니다. 임대(`commerce.relay-lease`)는 상품 이벤트와 쿠폰 명령도 함께 쓰므로 값을 줄일 때 세 경로의 처리 시간을 확인합니다.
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
    loop 10초마다, 1분 넘은 PAYING·UNKNOWN 시도
        R->>PG: paymentKey로 조회
        Note over R,PG: 응답의 orderId와 우리 attemptId 대조
        alt 주문 금액 전액 승인 · 취소 없음
            PG-->>R: 승인액과 잔액 일치
            activate R
            Note over R: DB 트랜잭션 · 조회한 승인 반영
            R->>R: 주문 PAID + 승인 결과 + outbox 기록
            deactivate R
        else PG 기록 없음 또는 승인 전
            R->>PG: 같은 attemptId로 승인 재전송
        else 금액 불일치 또는 취소 이력
            Note over R,O: 주문은 PAYING 유지<br/>거래 대사에서 불일치 기록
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
    Note over R: 30분 넘게 결론이 없으면<br/>MANUAL_REVIEW + ALERT 로그
```

- 서킷이 열려 호출 자체를 안 한 경우는 「모름」과 구분해, 대사가 건드리지 않은 시도만 `READY`·주문 `PENDING`으로 되돌립니다.
- `MANUAL_REVIEW`로 넘어가도 쿠폰은 예약을 유지합니다. 30분은 시도 생성 시각부터 셉니다.
- 한 회차 최대 200건을 차례로 처리하므로 불명 건이 쌓이면 인계가 늦어집니다(측정 결과 없음).
- 근거: [ADR 0002](../adr/0002-payment-result-unknown.md)(재현 시험 목록 포함), 설정 `reconcile-after` 1분·`manual-review-after` 30분은 `services/order/boot/src/main/resources/application.yml`.

### 2-1. 상태 두 개 — 응답을 잃으면 주문과 시도가 다르게 멈춘다

주문 상태는 구매 진행 상황을, 결제 시도 상태는 개별 승인 요청의 처리 결과를 나타냅니다. 승인 응답을 받지 못하면 주문은 `PAYING`에 머물고 시도만 `UNKNOWN`이 됩니다. 만료 배치는 `PENDING` 주문만 만료시키므로, 결과를 모르는 동안 재고는 풀리지 않습니다.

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

- 세 갈래를 구별합니다: ① 결제하기 중 품절 → PG까지 안 감 ② 승인 뒤 쿠폰 확정 거절 → 위 보상 ③ 승인 응답 유실 → 보상할 근거가 없으므로 재고·쿠폰 예약을 유지하고 대사(2절).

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
    participant K@{ "type": "queue" } as Kafka

    C->>GW: POST …/queue<br/>(대기열 쿠폰만)
    GW->>CP: 요청 제한 통과
    CP->>RD: 대기열에 합류
    loop 1초마다 입장 배치
        CP->>RD: 입장권 발급<br/>(초당 500명, 유효 60초)
    end
    C->>GW: POST …/entries
    GW->>CP: 요청 제한 통과
    CP->>RD: 응모·입장권·한도를<br/>한 번에 판정 → WON
    activate DB
    Note over CP,DB: DB 트랜잭션 · 접수 기록
    CP->>DB: 응모 ACCEPTED 저장
    deactivate DB
    CP-)K: coupon-issue-requests
    CP-->>C: 202 접수 (발급 완료 아님)
    K-)CP: 소비<br/>(coupon-issuer)
    activate DB
    Note over CP,DB: DB 트랜잭션 · 최종 발급 판정
    alt 발급 여유 있음
        CP->>DB: 발급 수 증가 + 쿠폰 생성 + 결과 ISSUED
    else 한도 소진
        CP->>DB: 결과 REJECTED
    end
    deactivate DB
    C->>CP: GET …/entries/me
    CP-->>C: PENDING · ISSUED · REJECTED
    Note over CP: 30초마다 재발행 배치<br/>(결과 없는 ACCEPTED를 다시 발행)
```

- 한도와 1인 1장의 최종 판정은 DB입니다. Redis는 거름망이라 틀려도 「덜 팔림」이나 「나중에 거절」로만 나타납니다.
- 대기열 없이 응모하는 쿠폰은 대기열 합류와 입장권 단계를 건너뜁니다. 한 템플릿의 발급 속도는 소비자 하나(파티션 하나)의 속도로 제한됩니다.
- 구현 세부: gateway 요청 제한은 초당 20·버스트 40이고 넘으면 429입니다. Redis 판정은 Lua 스크립트 한 번(원자적)이고, 대기열은 정렬 집합(ZSET)입니다. 발급은 `user_coupons`의 `UNIQUE(issue_key)`가 중복을 막고, 재발행 배치는 잃은 Redis 키를 DB 기준으로 다시 엽니다. 접수 메시지의 키는 `templateId`입니다.
- 근거: [ADR 0003](../adr/0003-first-come-coupon-loss.md)(유실 재현 시험 8개, 부하 수치 없음), 입장 속도는 `services/coupon/boot/src/main/resources/application.yml`의 `coupon.first-come`.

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
    participant K@{ "type": "queue" } as Kafka
    participant CT as catalog
    participant OS as OpenSearch

    A->>O: PATCH /api/v1/products/:id<br/>(ADMIN)
    activate O
    Note over O: DB 트랜잭션 · 상품 변경
    O->>O: 상품·SKU 변경 + 버전 증가 + product_events 기록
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
- OpenSearch 장애는 타임아웃·오류·서킷이 열림·별칭 없음 중 하나입니다. 전체 재색인은 ShedLock 임대로 worker 중 하나만 돌고, 소비를 멈추지 않는 대신 모든 worker의 색인 소비자가 스캔 중 받은 변경을 새 인덱스에도 같은 버전으로 쓴 뒤 별칭을 한 번에 바꿉니다([ADR 0010](../adr/0010-reindex-with-multiple-workers.md)). 별칭이 없는 첫 배포에는 기동 뒤 같은 임대로 한 번 만듭니다.
- 상품 행과 모든 SKU를 PK 오름차순으로 잠그고 변경과 이벤트를 함께 커밋합니다. 커밋 직후 비동기로 깨운 상품 릴레이가 `productId` 키로 발행하고, 같은 릴레이가 놓친 신호와 재시도를 조회합니다(`commerce.product-events-poll-delay`, 기본 5초). 검색은 색인과 원본 확인을 거치므로 일시적인 색인 지연을 허용합니다. 한가한 인스턴스에서 이전 0.5초 주기의 정기 조회 횟수를 10분의 1로 줄이는 대신, 발행 가능 시각부터 다음 복구 조회까지 약 0~5초가 추가될 수 있습니다.
- 색인은 상품별 `version`을 OpenSearch의 external version으로 써서 늦게 온 옛 사건을 버립니다. 쓰기 별칭은 `products`, 검색 별칭은 판매중만 보이는 `products-visible`이고 분석기는 nori입니다.
- 근거: [검색·랭킹의 장애 대응](../../.claude/rules/architecture-messaging.md#검색랭킹의-장애-대응), 검색 설정은 `services/catalog/boot/src/main/resources/application.yml`.

## 5. 흐름별 참여 서비스와 실행 시점

| 흐름 | 누가 | 언제(트리거·주기) | 왜 |
|---|---|---|---|
| 1 주문·결제 | 구매자 → order → coupon·PG → Kafka → coupon·notification·catalog | 주문 이벤트·쿠폰 사용 명령은 커밋 직후 릴레이를 깨우고, 복구 조회는 각각 기본 2초 | 돈과 쿠폰이 어긋나지 않게 |
| 2 결과 불명·대사 | order 대사 배치, PG 웹훅 | 10초마다(1분 지난 시도), 웹훅 도착 시 | 응답을 잃어도 돈·쿠폰이 풀리지 않게 |
| 3 선착순 쿠폰 | 구매자 → coupon → Redis·DB·Kafka | 이벤트 시작 직후 몰림, 입장 1초·재발행 30초 | 몰려도 한도·1인 1장이 깨지지 않게 |
| 4 상품 → 색인·검색 | 관리자 → order → catalog | 상품 변경 커밋 직후 릴레이 실행 요청, 복구 조회 기본 5초 | 검색은 후보, 가격·재고 판정은 order DB |

## 6. 관련 흐름과 설계 규칙

| 흐름 | 규칙(정본) |
|---|---|
| 인기 순위·전시 조회 | [현재 전송 계약](../../.claude/rules/architecture-messaging.md#현재-전송-계약)의 「인기 순위」 행, [전시 읽기의 장애 대응](../../.claude/rules/architecture-messaging.md#전시-읽기의-장애-대응) |
| 취소·복원 | [쿠폰 명령의 Kafka 전환](../../.claude/rules/architecture-messaging.md#쿠폰-명령의-kafka-전환)(`RESTORE`), [잠금 순서](../../.claude/rules/architecture.md#도메인-이벤트와-잠금-순서)의 `CancelOrderService` 행 |
| 주문 만료 | [잠금 순서](../../.claude/rules/architecture.md#도메인-이벤트와-잠금-순서)의 `OrderExpiryHandler` 행 |
