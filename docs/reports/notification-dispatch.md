# 주문 알림의 비동기 처리와 분산 발송 제어

## 목차

- [알림 발송 아키텍처](#알림-발송-아키텍처)
- [결제 커밋과 Kafka 발행 사이의 아웃박스](#결제-커밋과-kafka-발행-사이의-아웃박스)
- [Kafka 소비 뒤에도 발송 작업을 DB에 남기는 이유](#kafka-소비-뒤에도-발송-작업을-db에-남기는-이유)
- [워커가 잠금과 임대로 작업을 나누는 방법](#워커가-잠금과-임대로-작업을-나누는-방법)
- [모든 워커가 업체 한도를 공유하는 방법](#모든-워커가-업체-한도를-공유하는-방법)
- [업체 거절과 응답 유실의 처리](#업체-거절과-응답-유실의-처리)

고객이 결제를 끝냈는데 알림 업체가 응답하지 않는다고 가정한다. 결제 API에서 직접 알림을 보내면 이미 끝난 결제의 화면까지 알림 업체를 기다린다. 외부 호출을 Kafka 컨슈머로만 옮겨도 그 컨슈머가 맡은 뒤 주문 이벤트가 밀린다. 우리 구현은 **주문은 결제를 확정하고, Kafka 컨슈머는 발송 작업을 저장하고, 발송 워커는 업체에 요청한다.** 각 단계가 어디까지 끝났는지 자기 DB에 남기므로 업체 장애가 결제나 이벤트 수신을 직접 멈추지 않는다. 주문의 결제·취소 이벤트가 만들어지는 시점은 [주문 한 건의 성공과 보상](order-payment-and-compensation.md)에서 다룬다.

## 알림 발송 아키텍처

```mermaid
flowchart LR
    %% 보고서에서 역할 색을 지정함
    subgraph ORDER["주문 서비스"]
        direction TB
        API["주문 API"] -->|"함께 커밋"| ODB[("주문 DB<br/>Outbox")]
        ODB -->|"미발행 이벤트"| RELAY["릴레이"]
    end

    RELAY -->|"발행"| K["Kafka"]

    subgraph NOTIFICATION["알림 서비스"]
        direction TB
        CONSUMER["Kafka 컨슈머"] -->|"작업 등록"| NDB[("알림 DB<br/>처리 이력과 발송 작업")]
        NDB <-->|"임대·결과"| WORKER["발송 워커"]
    end

    K -->|"소비"| CONSUMER
    WORKER -->|"한도 확인"| V[("Valkey<br/>공용 발송 한도")]
    WORKER -->|"발송 요청"| PROVIDER["외부 알림 서비스"]

    style ORDER fill:#94a3b818,stroke:#94a3b8
    style NOTIFICATION fill:#94a3b818,stroke:#94a3b8
    classDef service fill:#dcfce7,color:#14532d,stroke:#16a34a,stroke-width:1.5px
    classDef infra fill:#dbeafe,color:#1e3a8a,stroke:#3b82f6,stroke-width:1.5px
    classDef external fill:#f3e8ff,color:#581c87,stroke:#9333ea,stroke-width:1.5px,stroke-dasharray:4 2
    class API,RELAY,CONSUMER,WORKER service
    class ODB,NDB,K,V infra
    class PROVIDER external
```

주문 DB와 알림 DB는 각각 MySQL을 사용한다. Kafka는 두 서비스 사이에서 주문 이벤트를 전달한다. 알림 컨슈머가 알림 DB에 발송 작업을 남기면, 발송 워커가 Valkey에서 공용 한도를 확인하고 외부 알림 서비스를 호출한다.

## 결제 커밋과 Kafka 발행 사이의 아웃박스

DB에 결제를 저장한 직후 주문 서버가 멈추면, 메모리에만 있던 알림 이벤트는 잃는다. 반대로 DB에 결제를 저장하기 전에 Kafka로 내보내면 결제가 롤백돼도 완료 알림이 나갈 수 있다. 그래서 주문 서비스는 **결제 상태와 보낼 이벤트를 같은 트랜잭션에 저장한다.** 여기서 아웃박스는 그 이벤트를 보관하는 DB 기록이다. 커밋하면 릴레이를 깨워 바로 발행을 시도하고, 신호를 놓치거나 발행에 실패하면 같은 릴레이가 주기적으로 미발행 기록을 찾아 보낸다.

## Kafka 소비 뒤에도 발송 작업을 DB에 남기는 이유

Kafka가 이벤트를 받은 뒤 주문 릴레이가 발행 완료를 기록하지 못하면 같은 이벤트가 다시 올 수 있다. 알림 컨슈머는 이벤트 ID를 **인박스**에 한 번만 기록한다. 인박스와 발송 작업을 같은 트랜잭션에 넣고 커밋 뒤에만 Kafka 오프셋을 넘긴다. 인박스만 먼저 저장하고 서버가 멈추면 다음에 같은 이벤트가 와도 중복으로 간주돼 알림이 빠질 수 있기 때문이다.

```mermaid
erDiagram
    direction LR
    inbox o|..o| notifications : "같은 이벤트 ID로 연결"
    inbox {
        string event_id PK "처리한 이벤트"
    }
    notifications {
        bigint id PK
        string event_id UK "이벤트당 발송 작업 한 건"
    }
```

처리 이력은 이벤트 ID가 기본 키다. 발송 작업에는 같은 ID에 유니크 제약을 두고, 두 기록은 한 트랜잭션에서 함께 저장한다. 그림의 선은 이벤트 ID를 통한 논리적 연결을 뜻한다.

**같은 이벤트를 세 번 보내도 인박스와 발송 작업은 각각 한 건이었다.** 여기까지는 발송할 일을 확보한 단계다. 고객에게 알림을 보낼 준비는 알림 DB에 남아 있고, 업체의 응답을 기다리는 일은 별도 워커가 맡는다.

## 워커가 잠금과 임대로 작업을 나누는 방법

여러 워커가 같은 대기열을 읽으면 한 작업을 동시에 고를 수 있다. 워커는 보낼 작업을 고르는 짧은 트랜잭션에서 다른 워커가 잠근 행을 건너뛴다(`FOR UPDATE SKIP LOCKED`). 가져간 행에 **30초 임대**를 기록한 뒤 트랜잭션을 닫고, 업체 호출은 그 밖에서 한다. 잠금이 풀린 뒤에도 임대가 남아 있어 다른 워커가 같은 작업을 곧바로 가져가지 않는다. 결과를 기록할 때는 임대를 받은 워커의 토큰으로 맞는 작업인지 확인한다.

한 번에 맡은 작업은 순서대로 보낸다. 먼저 맡은 작업이 늦어지면 뒤 작업에 쓸 임대 시간도 줄어든다. 워커는 남은 시간이 5초보다 짧아지면 새 발송을 시작하지 않는다. 이 5초는 발송을 시작할지 판단하는 기준이다. 업체 호출이 끝난 뒤 결과를 DB에 저장하는 데 걸리는 시간도 임대 안에서 고려해야 한다.

작업을 맡은 뒤 발송 시작을 기록하기 전에 워커가 멈추면, 임대가 끝난 뒤 다른 워커가 가져갈 수 있다. 발송 시작을 기록한 뒤 중단되면 업체가 이미 접수했을 수 있으므로 **발송 결과 미확인**으로 옮긴다. 임대 만료는 작업을 다시 맡을 수 있는지 알려 주지만 업체의 접수 결과까지 알려주지는 않는다.

**한 워커가 업체 응답을 기다리는 동안 다른 워커가 다음 작업을 처리했다.** 한 알림 서비스 프로세스에서 워커를 두 번 실행해 확인했다. 51건을 준비하자 첫 워커는 50건을 맡고 두 번째 워커는 남은 한 건을 보냈다. 업체 요청과 접수 상태가 모두 51건으로 일치했다.

## 모든 워커가 업체 한도를 공유하는 방법

업체 한도가 초당 200건이라고 가정하자. 워커마다 200건씩 허용하면 워커가 두 대일 때 합계가 400건까지 늘어난다. 그래서 모든 워커가 Valkey의 키 하나에서 발송 한도를 공유한다.

공용 카운터를 초가 바뀔 때마다 초기화하면 경계 앞뒤로 요청이 몰릴 수 있다. 예를 들어 12시 00분 00.900초에 200건을 허용하고 01.100초에 200건을 더 허용하면, 각 초의 카운터는 200이지만 0.2초 사이에 400건이 통과한다. **1초 슬라이딩 윈도우**는 요청이 들어올 때마다 그 시점에서 직전 1초를 센다. 두 번째 요청 묶음이 들어와도 앞선 200건이 아직 집계에 남아 있으므로 발송을 미룬다.

워커는 업체 호출 직전에 Valkey 서버 시각을 기준으로 슬롯을 확보한다. Lua 스크립트 한 번으로 1초가 지난 슬롯을 지우고 남은 수를 센 뒤, 여유가 있으면 새 슬롯을 기록한다. 여러 워커가 동시에 요청해도 같은 빈자리를 중복으로 가져가지 않는다. 한도가 찼으면 가장 오래된 슬롯이 빠지는 시각을 기준으로 다음 발송 시각을 기록한다. Valkey에 접근할 수 없을 때도 작업을 남겨 두고 다음에 시도한다.

```mermaid
---
config:
  themeCSS: |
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
    participant W as 발송 워커
    participant DB as 알림 DB
    participant V as Valkey
    participant P as 외부 알림 서비스
    W->>DB: 발송 작업 조회 (SKIP LOCKED)
    W->>DB: 임대 토큰과 만료 시각 저장
    DB-->>W: 임대 커밋
    W->>V: 최근 1초의 공용 발송 슬롯 확인
    alt 슬롯 확보
        V-->>W: 슬롯 할당
        W->>DB: 발송 시작 기록
        W->>P: 알림 발송 요청
        P-->>W: 접수 결과
        W->>DB: 임대 토큰을 대조해 결과 저장
    else 한도 소진
        V-->>W: 다음 시도까지 대기 시간
        W->>DB: 다음 발송 시각 기록
    end
```

작업 임대가 커밋된 뒤 공용 한도를 확인한다. 슬롯이 없으면 발송 요청을 미루고 다음 시도 시각만 남긴다.

**두 Valkey 연결에서 슬롯을 20번 동시에 요청했을 때 공용 한도 2건만 통과했다.** 실험에서는 초당 2건으로 낮춰 공유 동작을 확인했다.

슬라이딩 윈도우 안에 여유가 있으면 여러 요청이 짧은 시간에 연달아 통과할 수 있다. 업체가 1초보다 짧은 단위로도 제한한다면 호출 간격까지 조절해야 한다. 검증에서는 외부 호출 전에 확보하는 슬롯 수를 셌다. 업체에 실제로 도착하는 초당 요청 수와 여러 인스턴스의 장시간 처리량은 별도 측정이 필요하다.

## 업체 거절과 응답 유실의 처리

업체가 429를 반환하면 재시도 안내 시간과 자체 백오프 중 더 긴 시간 뒤 다시 요청한다. 업체가 요청을 거절한 경우에는 실패로 기록한다. 업체 응답 자체를 잃으면 접수 여부가 불명확하므로, 재발송 전에 결과를 확인할 방법이 필요하다.

로컬 모의 알림톡은 주문 이벤트 ID를 멱등키로 보내고, 응답을 잃으면 같은 키로 기존 접수를 조회한다. 업체가 이미 접수한 경우 응답에 해당하는 메시지 ID를 찾아 접수 완료를 기록한다. 이 사례를 재현했을 때 발송 요청은 한 건으로 유지됐다. 배포 설정의 Amazon SES 메일 경로에는 같은 키로 접수 여부를 확인하는 절차가 없어, 결과를 잃으면 미확인으로 남기고 자동 재발송을 멈춘다. 여기서 확인한 완료 상태는 업체 접수다. 고객 기기의 실제 수신까지는 별도 확인이 필요하다.

[GitHub 실험 브랜치](https://github.com/alstn113/commerce/tree/experiment/notification-dispatch) · [재현 방법](https://github.com/alstn113/commerce/blob/experiment/notification-dispatch/docs/experiments/notification-dispatch.md#%EC%8B%A4%ED%96%89) · [실행 결과](https://github.com/alstn113/commerce/blob/experiment/notification-dispatch/docs/experiments/notification-dispatch.md#%EA%B2%B0%EA%B3%BC)

**확인한 값**은 이벤트 하나당 발송 작업 수, 여러 워커의 슬롯 통과 건수, 업체 접수 건수다. 운영에서는 발송 대기 작업의 최대 경과 시간과 업체 429 비율을 함께 본다. 결과 미확인 작업은 발송 대기 건수에 잡히지 않아 별도로 센다.
