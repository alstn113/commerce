# 주문·결제의 분산 트랜잭션과 보상 처리

## 목차

- [재고 확보에서 결제 승인까지](#재고-확보에서-결제-승인까지)
  - [쿠폰 예약에서 응답을 잃은 경우](#쿠폰-예약에서-응답을-잃은-경우)
- [승인 뒤 쿠폰 확정과 알림](#승인-뒤-쿠폰-확정과-알림)
- [승인 뒤 보상이 필요한 경우](#승인-뒤-보상이-필요한-경우)
  - [취소 응답을 잃은 뒤의 재처리](#취소-응답을-잃은-뒤의-재처리)

고객이 20,000원 상품에 3,000원 쿠폰을 적용해 17,000원을 결제한다. 주문 서비스는 재고를 확보하고 쿠폰 서비스는 쿠폰을 예약한다. PG에서 결제 승인을 확인하면 쿠폰 사용을 확정하고 결제 알림을 보낸다. 어느 한쪽에서 실패해도 앞 단계가 이미 끝났을 수 있으므로, 무엇을 되돌릴지는 **실패가 확인된 시점**에 따라 달라진다.

```mermaid
flowchart LR
    %% 보고서에서 역할 색을 지정함
    C["고객"] -->|"결제하기와 승인"| O["주문 서비스"]
    O --> DB["주문 DB(MySQL)<br/>재고·결제 상태·아웃박스"]
    O -->|"예약 결과를 기다림"| CP["쿠폰 서비스"]
    O -->|"결제 승인·취소"| PG["결제대행사"]
    DB --> R["릴레이"] --> K["Kafka"]
    K -->|"쿠폰 확정·해제 명령"| CP
    CP -->|"쿠폰 처리 결과"| K
    K -->|"처리 결과 소비"| O
    K -->|"결제·취소 이벤트"| N["알림 서비스"]

    classDef customer fill:#ffedd5,color:#7c2d12,stroke:#ea580c,stroke-width:1.5px
    classDef service fill:#dcfce7,color:#14532d,stroke:#16a34a,stroke-width:1.5px
    classDef infra fill:#dbeafe,color:#1e3a8a,stroke:#3b82f6,stroke-width:1.5px
    classDef external fill:#f3e8ff,color:#581c87,stroke:#9333ea,stroke-width:1.5px,stroke-dasharray:4 2
    class C customer
    class O,CP,R,N service
    class DB,K infra
    class PG external
```

주문 DB에는 주문과 재고, 결제 시도와 보낼 메시지가 남는다. 쿠폰의 사용 상태는 쿠폰 서비스가 바꾸고 결제 승인·취소는 PG가 처리한다. 주문의 시작점인 [장바구니와 주문서](checkout-and-inventory.md)에서 넘어오면, 여기서는 별도 서비스를 차례로 호출할 때 끝난 단계와 남은 단계를 어떻게 판정하는지 본다.

## 재고 확보에서 결제 승인까지

```mermaid
flowchart LR
    %% 보고서에서 역할 색을 지정함
    A["결제하기"] --> B["주문 생성과 재고 확보"]
    B --> C["쿠폰 예약<br/>3,000원"]
    C --> D["PG에 결제 승인 요청<br/>17,000원"]
    D -->|"승인 성공"| E["주문 결제 완료<br/>쿠폰 확정 요청과 결제 알림 이벤트"]
    D -->|"승인 거절"| F["쿠폰 예약 해제 요청<br/>주문은 결제 대기"]
    F -->|"결제 기한 내 재시도"| C
    F -->|"주문 기한 만료"| G["주문 종료와 재고 반환"]

    classDef customer fill:#ffedd5,color:#7c2d12,stroke:#ea580c,stroke-width:1.5px
    classDef service fill:#dcfce7,color:#14532d,stroke:#16a34a,stroke-width:1.5px
    classDef external fill:#f3e8ff,color:#581c87,stroke:#9333ea,stroke-width:1.5px,stroke-dasharray:4 2
    class A customer
    class B,C,E,F,G service
    class D external
```

재고 확보와 주문 저장은 주문 DB에서 함께 처리한다. 쿠폰 예약과 결제 승인은 각각 쿠폰 서비스와 PG가 처리한다. 카드가 거절되면 해당 시도에서 예약한 쿠폰을 해제한다. 고객이 기한 안에 다른 카드로 결제할 수 있도록 재고는 주문에 남겨 두고, 같은 쿠폰을 쓰려면 새 결제 시도에서 다시 예약한다.

주문 DB의 트랜잭션은 쿠폰 서비스의 예약이나 PG에서 승인된 결제를 되돌릴 수 없다. 예를 들어 주문이 남고 쿠폰 예약 응답만 끊겼다면, 주문을 롤백하는 것만으로는 쿠폰에 남은 예약을 해제할 수 없다. 각 서비스가 자기 상태를 기록하고 이미 끝난 단계에는 해제나 취소를 요청하는 이유다. 승인 결과까지 모르는 경우에는 바로 보상하지 않고 먼저 PG에 확인한다. [승인 응답 유실의 처리 기준](payment-approval-recovery.md)

### 쿠폰 예약에서 응답을 잃은 경우

쿠폰을 지금 쓸 수 있는지 PG 호출 전에 확인해야 한다. 할인 3,000원이 적용된 주문에 먼저 17,000원을 승인받고 나중에 쿠폰 예약이 거절되면, 그 금액으로 주문을 그대로 이행할 근거가 없어진다. 그래서 주문 서비스는 결제 시도를 먼저 기록하고 그 시도의 ID로 쿠폰을 예약한다. 명시적으로 거절되면 그 결제 시도를 닫는다. 예약 응답을 잃었다면 쿠폰 쪽에는 예약이 남았을 수 있어, 같은 시도의 예약을 해제하라는 명령도 기록한다.

카드 거절이 확인되면 같은 시도의 쿠폰은 풀고, 다른 카드로 시도할 수 있도록 주문의 재고는 시작 기한까지 남겨 둔다. 결제 승인 결과가 불명확하면 [결제 승인 복구](payment-approval-recovery.md)에서 먼저 결과를 확인한다.

## 승인 뒤 쿠폰 확정과 알림

PG에서 결제 승인을 확인하면 주문 서비스는 주문을 결제 완료로 바꾸면서 **쿠폰 확정 요청과 결제 완료 이벤트**를 같은 트랜잭션에 저장한다. 이 기록을 아웃박스라고 한다. 커밋 뒤 전송에서 실패해도 저장된 요청을 다시 보낼 수 있다. 쿠폰 서비스는 확정 요청을 처리하고, 알림 서비스는 결제 완료 이벤트를 받아 별도로 발송한다. 현재 구조에서는 쿠폰 사용이 확정되기 전에 결제 완료 알림이 먼저 나갈 수 있다.

결제 완료 이벤트를 받은 뒤 알림 서비스가 작업을 중복 없이 저장하고 발송하는 과정은 [주문 알림 보고서](notification-dispatch.md)에서 다룬다.

## 승인 뒤 보상이 필요한 경우

쿠폰 서비스가 사용 확정을 처리할 수 없다고 최종 거절하면 주문 서비스는 주문을 보류한다. 검증에서는 상태가 어긋난 경우를 만들려고 **예약 할인 3,000원**과 **확정 요청 할인 2,999원**을 다르게 보냈다. 평소에는 예약 때 받은 할인액을 확정 요청에 그대로 사용한다. 이 시험은 결제 이후 쿠폰 확정이 최종 거절됐을 때 주문을 되돌릴 수 있는지 확인한 경우다.

```mermaid
---
config:
  themeCSS: |
    line.actor-line { stroke: #94a3b8; stroke-width: 1px; opacity: 0.7; }
    rect.labelBox, rect.note { fill: rgba(100,116,139,0.10); stroke: #94a3b8; }
    rect.note { filter: none; }
    .loopLine { stroke: #94a3b8; }
    text.actor, text.actor tspan { fill: #1e293b !important; }
    rect.actor[name="O"] { fill: #dcfce7 !important; stroke: #16a34a !important; stroke-width: 1.5px; }
    rect.actor[name="DB"], rect.actor[name="K"] { fill: #dbeafe !important; stroke: #3b82f6 !important; stroke-width: 1.5px; }
    rect.actor[name="PG"] { fill: #f3e8ff !important; stroke: #9333ea !important; stroke-width: 1.5px; stroke-dasharray: 4 2; }
---
sequenceDiagram
    participant O as 주문 보상 작업
    participant DB as 주문 DB
    participant PG as PG사
    participant K as Kafka
    O->>DB: 보류 주문의 취소 요청과 멱등키 기록
    O->>PG: 남은 승인 금액 취소 요청
    alt 취소 응답 유실
        Note over O: 주문을 보류 상태로 유지
        O->>PG: 다음 보상 실행에서 같은 멱등키로 재요청
        opt 재요청 응답으로 취소를 확인할 수 없음
            O->>PG: 실제 결제의 취소 상태 조회
        end
        Note over O: PG 취소 확인 뒤 후속 처리
    else 정상 응답
        PG-->>O: 취소 완료
    end
    O->>DB: 주문 취소·재고 반환·Outbox 기록을 함께 커밋
    O-)K: 릴레이를 통해 쿠폰 해제 명령과 취소 이벤트 발행
```

보상 작업은 취소 요청과 멱등키를 먼저 저장한 뒤 HTTP로 PG에 남은 승인 금액의 취소를 요청한다. 응답을 잃으면 같은 취소를 확인하거나 이어 간다. PG 취소가 확인되면 주문 DB 트랜잭션에서 주문을 취소하고 재고를 돌려준다. 같은 트랜잭션의 아웃박스에 쿠폰 해제 명령과 주문 취소 이벤트를 기록해 Kafka로 보낸다. 쿠폰 서비스가 해제 명령을 처리하면 쿠폰을 다시 쓸 수 있고, 알림 서비스는 취소 이벤트를 받아 후속 알림을 보낸다.

결제 알림을 쿠폰 확정 이후로 미루는 선택도 가능하다. 그러면 최종적으로 취소될 주문에 결제 완료 알림이 먼저 갈 수 있는 구간을 줄일 수 있지만, 쿠폰 확정 응답이 늦을 때 결제 승인 안내도 함께 늦어진다. 현재 결제 완료 이벤트는 PG에서 승인을 확인해 주문에 반영할 때 기록한다. 그래서 취소가 확정되면 그 사실을 별도 이벤트로 남겨 이미 받은 안내 이후에도 고객이 상태를 알 수 있게 한다.

### 취소 응답을 잃은 뒤의 재처리

**17,000원 취소 응답을 잃은 뒤 다시 실행해도 취소액은 17,000원으로 유지됐다.** 모의 PG에 취소가 반영된 직후 응답을 끊자 주문은 보류 상태에 남았다. 보상 작업을 다시 실행한 뒤 재고와 쿠폰이 한 번씩 돌아왔고, 주문 취소 이벤트도 한 건만 남았다.

이미 부분 취소한 주문에서는 남은 승인 금액과 남은 재고만 돌려놨다.

[GitHub 실험 브랜치](https://github.com/alstn113/commerce/tree/experiment/order-compensation) · [재현 방법](https://github.com/alstn113/commerce/blob/experiment/order-compensation/docs/experiments/order-compensation.md#%EC%8B%A4%ED%96%89) · [실행 결과](https://github.com/alstn113/commerce/blob/experiment/order-compensation/docs/experiments/order-compensation.md#%EA%B2%B0%EA%B3%BC)

쿠폰 서비스가 멈춘 동안에는 주문 쪽에 보낼 명령이 남는다. 별도 검증에서는 쿠폰 서비스를 다시 띄운 뒤 해당 명령을 전달해 후속 처리를 이어 갔다. 이 결과와 취소 응답 유실 검증은 각각 서비스 간 전달 복구와 PG 취소 중복 방지를 확인한다.

보류 주문을 취소할 때는 PG 응답이 올 때까지 주문 행 잠금을 유지한다. 보상 처리 중 같은 주문을 다른 작업이 변경하지 못하지만, PG가 느리면 그 작업도 기다린다. 잠금 시간을 줄이려면 취소 작업을 먼저 저장하고 PG를 트랜잭션 밖에서 호출하는 방법이 있다. 이 경우 취소 결과를 반영할 때 주문 상태를 다시 확인해야 한다.

검증에서는 **주문과 쿠폰 상태, 재고 반환, PG 취소 여부**를 확인했다. 보상 처리량과 결제 알림 및 취소 알림이 고객에게 도착하는 순서와 간격은 측정하지 않았다. 운영에서 보상 지연을 보려면 취소 확정부터 재고 반환과 쿠폰 해제가 끝날 때까지 걸린 시간, 가장 오래된 보상 작업의 대기 시간을 각각 본다.
