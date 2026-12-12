# 주문·결제의 분산 트랜잭션과 보상 처리

## 목차

- [재고 확보에서 결제 승인까지](#재고-확보에서-결제-승인까지)
  - [쿠폰 예약에서 응답을 잃은 경우](#쿠폰-예약에서-응답을-잃은-경우)
- [승인 뒤 쿠폰 확정과 알림](#승인-뒤-쿠폰-확정과-알림)
- [승인 뒤 보상이 필요한 경우](#승인-뒤-보상이-필요한-경우)
  - [취소 응답을 잃은 뒤의 재처리](#취소-응답을-잃은-뒤의-재처리)

고객이 20,000원 상품에 3,000원 쿠폰을 적용해 17,000원을 결제한다. 주문 서비스는 재고를 확보하고 쿠폰을 예약한 뒤 결제대행사(PG)에 승인을 요청한다. 승인을 확인하면 주문을 결제 완료로 바꾸고 쿠폰 서비스에 사용 확정을 요청한다.

카드 승인이 거절되면 쿠폰 예약을 풀고 다른 카드로 다시 결제할 수 있도록 재고는 남겨 둔다. PG 승인 뒤에 쿠폰 사용 확정이 거절되면 할인을 적용할 수 없는데도 17,000원 승인은 남는다. 주문 DB의 트랜잭션을 롤백해도 PG 승인이나 쿠폰 예약은 되돌릴 수 없다. 이때는 별도로 승인을 취소하고 재고와 쿠폰을 돌려준다.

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

[장바구니와 주문서](checkout-and-inventory.md)에서 고객이 결제하기를 누르면 주문 서비스가 주문과 재고 변경을 같은 DB에 저장한다. 결제 시도와 다른 서비스에 보낼 메시지도 주문 DB에 남긴다. 쿠폰의 사용 상태는 쿠폰 서비스가 바꾸고 결제 승인·취소는 PG가 처리한다.

각 서비스가 자기 DB에 변경을 커밋하고 이후 단계에서 실패가 확정되면 앞서 처리한 결제나 예약을 취소·해제한다. 이런 보상 절차로 여러 서비스의 상태를 맞추는 방식을 **Saga**라고 한다. 이 방식에서는 주문이 결제 완료여도 쿠폰은 아직 예약 상태일 수 있다. 주문 서비스는 후속 작업을 아웃박스에 기록해 전송에 실패하면 다시 보낸다.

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

주문 서비스는 재고를 확보한 뒤 쿠폰 예약 결과를 기다린다. 할인 3,000원을 적용해 먼저 17,000원을 승인받았다가 쿠폰 예약이 거절되면 그 금액으로 주문을 이행할 근거가 없어진다. 예약에 성공하면 할인액을 뺀 금액으로 PG에 승인을 요청한다.

카드 승인이 거절되면 해당 시도에서 예약한 쿠폰의 해제를 요청한다. 고객이 결제 시작 기한 안에 다른 카드로 다시 결제할 수 있도록 재고는 주문에 남겨 둔다. 같은 쿠폰을 쓰려면 새 결제 시도에서 다시 예약한다.

재결제 테스트에서는 첫 카드가 거절돼 쿠폰이 풀린 뒤 같은 주문과 쿠폰으로 다시 결제했다. 결제 시도 ID는 바뀌었고 두 번째 결제가 끝나자 쿠폰은 사용 상태가 됐다.

승인 응답만 끊겼다면 이미 결제됐을 수 있어 쿠폰 예약을 유지한다. [승인 응답 유실의 처리 기준](payment-approval-recovery.md)

### 쿠폰 예약에서 응답을 잃은 경우

주문 서비스는 결제 시도를 먼저 기록하고 그 시도의 ID로 쿠폰을 예약한다. 쿠폰 서비스가 명시적으로 거절하면 예약을 해제할 필요가 없어 해당 시도만 닫는다. 응답을 잃었다면 쿠폰 서비스에 예약이 남았을 수 있다. 이때는 같은 시도의 예약을 해제하라는 명령도 기록한다.

예약 결과를 모르는 단계에서는 아직 PG에 승인을 요청하지 않았다. PG에 요청을 보낸 뒤 응답을 잃었다면 [결제 승인 복구](payment-approval-recovery.md) 절차를 따른다.

## 승인 뒤 쿠폰 확정과 알림

PG 승인을 확인하면 주문 서비스는 주문을 결제 완료로 바꾸면서 **쿠폰 확정 요청과 결제 완료 이벤트**를 같은 트랜잭션에 저장한다. 이렇게 보낼 메시지를 남기는 곳이 아웃박스다. 커밋 뒤 릴레이가 두 메시지를 Kafka로 보내면 쿠폰 서비스와 알림 서비스가 각각 처리한다.

결제 완료 이벤트는 PG 승인과 주문 DB 반영이 끝난 시점에 발생한다. 쿠폰 확정까지 기다렸다가 알림을 보내면 나중에 취소될 주문에 결제 완료 알림이 먼저 갈 가능성은 줄지만 쿠폰 처리가 밀릴 때마다 알림도 늦어진다. 현재는 두 작업이 서로를 기다리지 않아 쿠폰 사용이 확정되기 전에 결제 완료 알림이 나갈 수 있다.

```mermaid
---
config:
  sequence:
    mirrorActors: false
  themeCSS: |
    line.actor-line { stroke: #94a3b8; }
    rect.actor[name="O"], rect.actor[name="C"], rect.actor[name="N"] { fill: #dcfce7 !important; stroke: #16a34a !important; }
    rect.actor[name="K"] { fill: #dbeafe !important; stroke: #3b82f6 !important; }
---
sequenceDiagram
    participant O as 주문 서비스
    participant K as Kafka
    participant C as 쿠폰 서비스
    participant N as 알림 서비스
    O-)K: 승인 커밋 뒤 쿠폰 확정 명령과 결제 이벤트 발행
    par 쿠폰 사용 확정
        K-)C: 쿠폰 확정 명령
        C-)K: 확정 결과
        K-)O: 확정 결과 전달
    and 결제 알림
        K-)N: 결제 이벤트 전달
        N->>N: 결제 알림 작업 생성
    end
    opt 쿠폰 확정 최종 거절
        O->>O: 주문 보류 후 결제 취소 처리
        O-)K: 취소 커밋 뒤 취소 이벤트 발행
        K-)N: 취소 이벤트 전달
    end
```

쿠폰 확정이 최종 거절돼 주문을 취소하면 취소를 커밋한 뒤 별도의 알림 작업이 생긴다. 알림 서비스가 결제 완료 이벤트를 받아 작업을 중복 없이 저장하고 발송하는 과정은 [주문 알림 보고서](notification-dispatch.md)에서 다룬다.

## 승인 뒤 보상이 필요한 경우

쿠폰 서비스의 응답이 늦는 동안에는 주문 서비스가 확정 명령을 다시 보낼 수 있다. 쿠폰 서비스가 할인액 불일치로 사용 확정을 최종 거절하면 같은 요청을 반복해도 해결되지 않는다. 주문 서비스는 주문을 보류하고 남은 승인 금액을 취소한다.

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
    rect.activation0, rect.activation1, rect.activation2 { fill: #fbcfe8 !important; stroke: #a23a67 !important; }
---
sequenceDiagram
    participant O as 주문 보상 작업
    participant DB as 주문 DB
    participant PG as PG사
    participant K as Kafka
    activate O
    O->>DB: 보류 주문의 취소 요청과 멱등키 기록
    DB-->>O: 취소 의도 커밋
    deactivate O
    activate O
    O->>DB: 보류 주문 행 잠금
    O->>PG: 남은 승인 금액 취소 요청
    alt 취소 확인
        PG-->>O: 취소 완료
        O->>DB: 주문 취소·재고 반환·Outbox 기록
        DB-->>O: 커밋
    else 취소 응답 유실
        Note over O,PG: 취소 응답 유실
        O->>DB: 롤백해 보류 상태 유지
    end
    deactivate O
    opt 취소를 커밋한 경우
        O-)K: 릴레이를 통해 쿠폰 해제 명령과 취소 이벤트 발행
    end
```

그림의 세로 막대는 주문 행을 잠그는 두 DB 트랜잭션이다. 첫 번째에서 취소 요청과 멱등키를 커밋한다. 두 번째에서는 주문을 다시 잠그고 PG 취소를 확인한 뒤 재고 반환과 주문 취소를 함께 커밋한다. 쿠폰은 해제 명령이 처리되면 다시 쓸 수 있다.

두 번째 트랜잭션에서 주문 행을 잠근 채 PG를 호출하면 같은 주문의 다른 변경과 취소를 한 번에 하나씩 처리할 수 있다. 대신 PG가 느리면 다른 작업도 기다린다. PG 호출을 잠금 밖으로 옮기려면 취소 진행 중에 허용할 변경을 정하고 결과를 반영할 때 주문 상태를 다시 확인해야 한다.

### 취소 응답을 잃은 뒤의 재처리

취소 응답을 잃으면 두 번째 트랜잭션만 롤백돼 주문은 보류 상태로 남는다. 첫 번째 트랜잭션에서 저장한 키로 같은 취소를 다시 요청할 수 있다. PG가 이미 취소된 결제라고 응답하면 결제 상세를 조회해 전액 취소됐는지 확인한다.

평소에는 예약 때 받은 할인액을 확정 요청에 그대로 쓴다. 검증에서는 결제 뒤에 쿠폰 확정이 거절되도록 **예약 할인 3,000원**과 **확정 요청 할인 2,999원**을 다르게 보냈다. 모의 PG가 취소를 반영한 직후 응답을 끊자 주문은 보류 상태에 남았다.

**17,000원 취소 응답을 잃은 뒤 보상 작업을 다시 실행해도 취소액은 17,000원으로 유지됐다.** 재고와 쿠폰은 한 번씩 돌아왔고 주문 취소 이벤트도 한 건만 남았다.

이미 부분 취소한 주문에서는 남은 승인 금액만 취소하고 아직 취소하지 않은 수량만 재고에 더했다.

[GitHub 실험 브랜치](https://github.com/alstn113/commerce/tree/experiment/order-compensation) · [재현 방법](https://github.com/alstn113/commerce/blob/experiment/order-compensation/docs/experiments/order-compensation.md#%EC%8B%A4%ED%96%89) · [실행 결과](https://github.com/alstn113/commerce/blob/experiment/order-compensation/docs/experiments/order-compensation.md#%EA%B2%B0%EA%B3%BC)

쿠폰 서비스가 멈춘 동안에는 주문 쪽에 보낼 명령이 남는다. 이때의 전달 복구는 PG 취소 중복 방지와 별도로 검증했다. 쿠폰 서비스를 다시 띄우자 남아 있던 명령이 전달돼 후속 처리가 이어졌다.

이미 만료된 주문에서 뒤늦게 승인을 확인한 경우에는 주문을 다시 이행하지 않는다. 이 경로에서는 주문 DB 트랜잭션 밖에서 PG 취소를 요청한다. [기한 이후의 승인 복구](payment-approval-recovery.md#기한-이후의-복구)

검증에서는 **주문과 쿠폰 상태, 재고 반환, PG 취소 여부**를 확인했다. 보상 처리량과 결제 알림 및 취소 알림이 고객에게 도착하는 순서와 간격은 측정하지 않았다. 운영에서 보상 지연을 보려면 취소 확정부터 재고 반환과 쿠폰 해제가 끝날 때까지 걸린 시간, 가장 오래된 보상 작업의 대기 시간을 각각 본다.
