# 주문 알림의 비동기 처리와 분산 발송 제어

## 목차

- [문제](#문제)
- [발송을 나눈 구조](#발송을-나눈-구조)
- [발송 워커의 흐름](#발송-워커의-흐름)
- [임대와 공용 한도를 쓴 이유](#임대와-공용-한도를-쓴-이유)
- [장애가 났을 때](#장애가-났을-때)
- [관련 자료](#관련-자료)

## 문제

고객의 결제는 끝났지만 외부 알림 서비스(Amazon SES·알림톡)가 응답하지 않는 상황을 가정한다. 결제 API가 알림을 직접 보내면 고객은 호출이 끝날 때까지 결제 결과를 기다린다. Kafka 컨슈머가 대신 보내면 결제 API는 바로 응답하지만 같은 파티션의 다음 주문 이벤트가 밀린다. 워커를 늘려도 외부 서비스의 발송 한도는 그대로여서, 워커마다 한도를 두면 합계가 한도를 넘는다.

## 발송을 나눈 구조

발송을 나누고, 앞 단계의 실패와 중복은 다음 단계가 흡수하게 했다.

| 단계 | 하는 일 | 막는 문제 |
|---|---|---|
| 주문 서비스 | 결제 상태와 이벤트를 **한 트랜잭션에** 아웃박스로 저장하고 릴레이가 Kafka로 발행한다 | 결제는 됐는데 이벤트가 사라지는 일 |
| 알림 컨슈머 | 이벤트 ID를 인박스에 기록하고 발송 작업을 같은 트랜잭션에 등록한다 | 이벤트 중복 수신 |
| 발송 워커 | SKIP LOCKED로 작업을 집고 30초 임대를 기록한 뒤 트랜잭션 밖에서 발송한다 | 응답을 기다리는 DB 연결 점유, 중복 발송 |
| 발송 한도 | 모든 워커가 Valkey 1초 슬라이딩 윈도우를 공유해 전체를 **초당 200건**으로 제한한다 | 워커를 늘릴 때 외부 서비스 한도 초과 |

초당 200건은 측정한 처리량이 아니라 설정값이다.

```mermaid
flowchart LR
    %% 보고서에서 역할 색을 지정함
    subgraph ORDER["order-service"]
        direction TB
        API["주문·결제 API"] -->|"결제 상태와 이벤트를 함께 커밋"| ODB[("order-db<br/>아웃박스")]
        ODB -->|"미발행 이벤트"| RELAY["릴레이"]
    end

    RELAY -->|"발행"| K["Kafka<br/>order-events"]

    subgraph NOTIFICATION["notification-service"]
        direction TB
        CONSUMER["Kafka 컨슈머"] -->|"인박스와 발송 작업 등록"| NDB[("notification-db<br/>인박스·발송 작업")]
        NDB <-->|"임대·결과"| WORKER["발송 워커"]
    end

    K -->|"소비"| CONSUMER
    WORKER -->|"한도 확인"| V[("Valkey<br/>공용 발송 한도")]
    WORKER -->|"회원 이메일 조회<br/>(SES 경로)"| USER["user-service"]
    WORKER -->|"발송 요청"| PROVIDER["외부 알림 서비스<br/>Amazon SES·알림톡"]

    style ORDER fill:#94a3b818,stroke:#94a3b8
    style NOTIFICATION fill:#94a3b818,stroke:#94a3b8
    classDef service fill:#dcfce7,color:#14532d,stroke:#16a34a,stroke-width:1.5px
    classDef infra fill:#dbeafe,color:#1e3a8a,stroke:#3b82f6,stroke-width:1.5px
    classDef external fill:#f3e8ff,color:#581c87,stroke:#9333ea,stroke-width:1.5px,stroke-dasharray:4 2
    class API,RELAY,CONSUMER,WORKER,USER service
    class ODB,NDB,K,V infra
    class PROVIDER external
```

로컬·시험 프로필은 모의 알림톡에, 배포 프로필은 Amazon SES에 보낸다. SES 경로는 발송 직전에 사용자 서비스에서 회원 이메일을 조회하고, 실패하면 SES를 호출하지 않고 같은 작업을 다시 시도한다.

## 발송 워커의 흐름

```mermaid
---
config:
  themeCSS: |
    .activation0 { fill: #bbf7d0 !important; stroke: #16a34a !important; stroke-width: 1.5px; }
    line.actor-line { stroke: #94a3b8; stroke-width: 1px; opacity: 0.7; }
    rect.labelBox, rect.note { fill: rgba(100,116,139,0.10); stroke: #94a3b8; }
    rect.note { filter: none; }
    .loopLine { stroke: #94a3b8; }
    text.actor, text.actor tspan { fill: #1e293b !important; }
    rect.actor[name="W"] { fill: #dcfce7 !important; stroke: #16a34a !important; stroke-width: 1.5px; }
    rect.actor[name="DB"], rect.actor[name="V"] { fill: #dbeafe !important; stroke: #3b82f6 !important; stroke-width: 1.5px; }
    rect.actor[name="P"] { fill: #f3e8ff !important; stroke: #9333ea !important; stroke-width: 1.5px; stroke-dasharray: 4 2; }
---
sequenceDiagram
    participant W as notification-service<br/>발송 워커
    participant DB as notification-db
    participant V as Valkey
    participant P as 외부 알림 서비스<br/>Amazon SES·알림톡
    activate W
    W->>DB: 발송 작업 조회 (SKIP LOCKED)
    W->>DB: CLAIMED, 임대 토큰과 만료 시각 저장
    DB-->>W: 커밋
    deactivate W
    W->>V: 최근 1초의 공용 발송 슬롯 확인
    alt 슬롯 확보
        V-->>W: 슬롯 할당
        activate W
        W->>DB: SENDING 기록
        DB-->>W: 커밋
        deactivate W
        W->>P: 알림 발송 요청
        P-->>W: 접수 결과
        activate W
        W->>DB: 임대 토큰을 대조해 결과 저장
        DB-->>W: 커밋
        deactivate W
    else 한도 소진
        V-->>W: 다음 시도까지 대기 시간
        activate W
        W->>DB: 다음 발송 시각 기록 (PENDING)
        DB-->>W: 커밋
        deactivate W
    end
```

1. 워커가 대기 작업을 최대 50건 집어 CLAIMED로 바꾸고 임대 토큰과 30초 만료 시각을 기록한 뒤 커밋한다. 잠금이 풀려도 임대가 남아 다른 워커가 같은 작업을 집지 않는다.
2. 호출 직전에 Valkey에서 슬롯을 확보한다. 만료 슬롯 정리, 개수 확인, 새 슬롯 기록을 Lua 스크립트 한 번으로 처리한다.
3. SENDING을 기록하고 트랜잭션 밖에서 외부 서비스를 호출한다.
4. 임대 토큰이 일치할 때만 결과를 기록한다. 접수되면 ACCEPTED이고, 이 상태는 외부 서비스 접수까지를 뜻한다.

## 임대와 공용 한도를 쓴 이유

외부 서비스가 응답할 때까지 행을 잠가 두면 DB 연결도 계속 점유한다. 그래서 작업을 고르는 짧은 트랜잭션만 잠그고 소유권은 임대 토큰이 지킨다. 늦게 돌아온 워커는 토큰이 달라 다른 워커의 작업을 덮어쓰지 못한다. 임대를 길게 잡으면 처리 시간은 늘지만 워커가 멈췄을 때 다음 워커가 맡기까지 오래 걸린다.

한도는 모든 워커가 같은 Valkey 키로 센다. 초마다 카운터를 초기화하면 경계에서 몰린다. 00.900초에 200건, 01.100초에 200건이 통과하면 0.2초 사이에 400건이 나간다. 슬라이딩 윈도우는 요청 시점의 직전 1초를 세므로 앞선 200건이 남아 있는 동안 다음 요청을 미룬다.

컨슈머는 인박스와 발송 작업을 같은 트랜잭션에 넣고 커밋한 뒤에만 오프셋을 커밋한다. 인박스만 먼저 저장하고 멈추면 다시 온 이벤트를 중복으로 보고 건너뛰어 알림이 빠진다.

## 장애가 났을 때

- **Kafka 발행에 실패하거나 신호를 놓친 경우:** 릴레이가 주기적으로 미발행 기록을 찾아 다시 발행한다.
- **같은 이벤트가 다시 온 경우:** 이벤트 ID 기본 키(인박스)와 유니크 키(발송 작업)로 한 건만 남는다.
- **워커가 멈춰 임대가 끝난 경우:** CLAIMED로 남은 행은 호출한 적이 없으므로 새 토큰으로 바로 다시 맡는다. SENDING으로 남은 행은 외부 서비스가 이미 접수했을 수 있어 UNKNOWN으로 옮기고 다시 보내지 않는다.
- **한도가 찼거나 Valkey에 닿지 못하는 경우:** 호출하지 않고 PENDING으로 미룬다. 한도가 찼으면 다음 슬롯이 비는 시각에, Valkey 장애면 1초 뒤에 다시 보며 시도 횟수는 올리지 않는다.
- **외부 서비스가 429로 거절한 경우:** 안내한 대기 시간과 자체 백오프(1초부터 두 배씩, 최대 64초) 중 더 긴 시간 뒤에 다시 시도하고, 기본 5회째 실패하면 DEAD로 닫는다. 영구 거절은 첫 시도에서 DEAD다.
- **응답을 잃은 경우:** 이미 접수됐을 수 있어 바로 다시 보내지 않는다. 알림톡은 주문 이벤트 ID를 멱등키로 보내 접수를 조회하고, 기록이 없으면 UNKNOWN으로 남긴다. SES는 멱등키가 없어 UNKNOWN으로 남기고 자동 재발송을 멈춘다.
- **사건 발생 30분이 지난 작업:** 보내지 않고 DEAD로 닫는다.

## 관련 자료

- [주문·결제의 분산 트랜잭션과 보상 처리](order-payment-and-compensation.md)
