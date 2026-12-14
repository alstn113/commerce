# 주문·결제의 분산 트랜잭션과 보상 처리

## 목차

- [문제](#문제)
- [설계·해결](#설계해결)
- [결제 흐름](#결제-흐름)
- [순서와 전송 방식의 이유](#순서와-전송-방식의-이유)
- [장애가 났을 때](#장애가-났을-때)
- [관련 자료](#관련-자료)

## 문제

고객이 20,000원 상품에 3,000원 쿠폰을 적용해 17,000원을 결제한다. 재고·결제 상태는 주문 DB에, 쿠폰 상태는 쿠폰 서비스에, 승인은 PG에 있어 한 트랜잭션으로 묶을 수 없다. 주문 DB를 롤백해도 받은 PG 승인이나 쿠폰 예약은 되돌아가지 않으므로, 단계의 순서와 호출 방식, 실패했을 때 되돌리는 방법을 정해야 한다.

## 설계·해결

1. 재고 확보 → 쿠폰 예약 → PG 승인 순으로, 되돌리기 쉬운 것부터 진행한다. 앞 단계가 실패하면 결제 전에 멈춘다.
2. 결과가 바로 필요한 쿠폰 예약과 PG 승인은 HTTP로, 쿠폰 해제와 사용 확정은 Kafka로 보낸다.
3. 카드 승인이 거절되면 쿠폰을 해제하고, 결제 시작 기한(기본 15분)까지 재고를 유지한다.
4. 승인 결과와 쿠폰 확정 요청을 한 트랜잭션으로 아웃박스에 기록해 쿠폰 서비스가 멈춰도 요청을 잃지 않는다.

```mermaid
---
config:
  flowchart:
    nodeSpacing: 30
    rankSpacing: 70
---
flowchart LR
    orderDb[("order-db<br/>재고·결제·아웃박스")]
    orders["order-service"]
    kafka@{ shape: h-cyl, label: "Kafka<br/>coupon-usage-commands<br/>coupon-usage-results" }
    coupons["coupon-service"]
    couponDb[("coupon-db<br/>쿠폰·사용 기록")]
    pg["PG(토스페이먼츠)"]

    orderDb --- orders
    orders <-.->|"명령 발행<br/>결과 소비"| kafka
    kafka <-.->|"명령 소비<br/>결과 발행"| coupons
    coupons --- couponDb
    orders -->|"HTTP 쿠폰 예약 (3초 타임아웃)"| coupons
    orders -->|"HTTP 결제 승인·취소"| pg

    classDef service fill:#dcfce7,color:#14532d,stroke:#16a34a,stroke-width:1.5px
    classDef infra fill:#dbeafe,color:#1e3a8a,stroke:#3b82f6,stroke-width:1.5px
    classDef external fill:#f3e8ff,color:#581c87,stroke:#9333ea,stroke-width:1.5px,stroke-dasharray:4 2
    class orders,coupons service
    class orderDb,couponDb,kafka infra
    class pg external
```

실선은 응답을 기다리는 HTTP, 점선은 Kafka다. 명령은 상태 변경과 같은 트랜잭션으로 아웃박스에 먼저 기록하고 릴레이가 Kafka로 보낸다. 각 서비스가 자기 DB에 커밋하고 실패하면 앞 단계를 취소·해제하는 이 방식을 Saga라고 한다.

## 결제 흐름

```mermaid
---
config:
  themeCSS: |
    .activation0 { fill: #bbf7d0 !important; stroke: #16a34a !important; stroke-width: 1.5px; }
    line.actor-line { stroke: #94a3b8; stroke-width: 1px; opacity: 0.7; }
    rect.labelBox, rect.note { fill: rgba(100,116,139,0.10); stroke: #94a3b8; }
    rect.note { filter: none; }
    text.actor, text.actor tspan { fill: #1e293b !important; }
    rect.actor[name="C"] { fill: #ffedd5 !important; stroke: #ea580c !important; stroke-width: 1.5px; }
    rect.actor[name="O"], rect.actor[name="CP"] { fill: #dcfce7 !important; stroke: #16a34a !important; stroke-width: 1.5px; }
    rect.actor[name="DB"] { fill: #dbeafe !important; stroke: #3b82f6 !important; stroke-width: 1.5px; }
    rect.actor[name="PG"] { fill: #f3e8ff !important; stroke: #9333ea !important; stroke-width: 1.5px; stroke-dasharray: 4 2; }
---
sequenceDiagram
    participant C as 고객
    participant O as 주문 서비스
    participant DB as order-db
    participant CP as 쿠폰 서비스
    participant PG as PG(토스페이먼츠)
    C->>O: 결제하기
    activate O
    O->>DB: 재고 차감, 주문 생성
    DB-->>O: 커밋
    deactivate O
    O->>CP: 쿠폰 예약 (HTTP)
    CP-->>O: 3,000원 할인 예약
    O->>PG: 17,000원 승인 요청 (HTTP)
    PG-->>O: 승인 성공
    activate O
    O->>DB: 결제 완료 처리, 쿠폰 확정 명령·결제 이벤트를 아웃박스에 기록
    DB-->>O: 커밋
    deactivate O
    O-->>C: 결제 완료
```

1. 재고 차감과 주문 생성을 커밋한다. 재고가 모자라면 멈춘다.
2. 쿠폰을 예약하고 할인액을 뺀 17,000원으로 PG에 승인을 요청한다. 예약이 거절되거나 응답이 없으면 PG를 부르지 않고 멈춘다.
3. 승인이 성공하면 주문을 결제 완료로 바꾸고 쿠폰 확정 명령·결제 이벤트를 아웃박스에 기록한다. 거절되면 쿠폰 해제 명령을 기록하고 주문을 결제 대기로 되돌린다.

## 순서와 전송 방식의 이유

재고와 쿠폰 예약은 DB 갱신과 해제 명령으로 풀리지만, PG 승인은 돈이 움직여서 PG 취소와 멱등키 재시도 창(14일) 관리가 필요하다. Enterprise Integration Patterns의 Compensating Action도 되돌리기 가장 어려운 동작을 마지막에 두라고 한다. 이 순서면 앞 단계가 실패해도 PG 호출 전에 멈추므로 돌릴 것은 재고와 쿠폰 예약뿐이다. 쿠폰 예약을 승인보다 먼저 하는 것도 같은 이유다. 17,000원을 승인받은 뒤 예약이 거절되면 그 금액의 근거가 사라진다.

HTTP와 Kafka는 다음 단계로 가려면 결과를 알아야 하는가로 나눴다. 쿠폰 예약은 할인액이 있어야 승인 금액을 정하고 PG 승인은 결과가 있어야 주문을 결제 완료로 바꾸므로 HTTP다. 쿠폰 해제와 확정은 고객이 기다릴 이유가 없지만 하나라도 잃으면 쿠폰이 예약 상태로 남거나 결제한 주문의 쿠폰이 쓰이지 않는다. 그래서 상태를 바꾸는 트랜잭션에서 아웃박스에 기록하고 Kafka로 보내며, 같은 명령 ID로 다시 보내도 쿠폰 서비스는 한 번만 처리한다. 토스 SLASH 24 발표도 출금과 입금은 HTTP로, 출금 취소는 메시징으로 보내는 같은 판단을 했다.

## 장애가 났을 때

아래 경우는 통합 시험과 E2E에서 재현해 확인했다.

- **재고가 모자란 경우:** 주문을 만들지 않고 멈춘다. 재고가 돌아오면 같은 주문서로 다시 결제한다.
- **쿠폰 서비스가 거절하거나 응답하지 않는 경우:** PG를 부르지 않고 멈추고 같은 주문으로 결제 준비를 다시 한다. 응답을 잃었다면 예약이 남았을 수 있어 같은 시도의 해제 명령을 기록하고, 해제가 먼저 닿으면 뒤늦은 예약을 거절한다. 서킷 브레이커가 열려 요청을 보내지 않았다면 해제 명령 없이 503이다.
- **카드 승인이 거절된 경우:** 쿠폰 해제를 요청하고 재고는 결제 시작 기한까지 유지한다. 기한 안이면 새 시도로 다시 결제하고(같은 쿠폰은 해제가 확인된 뒤 다시 예약), 지나면 주문을 종료해 재고를 반환한다.
- **승인 응답만 끊긴 경우:** PG가 이미 승인했을 수 있어 쿠폰 예약과 재고를 유지하고, 승인 복구가 저장한 결제 키로 PG에 조회한다.
- **쿠폰 서비스가 멈춘 경우:** 명령은 아웃박스에 남았다가 서비스가 돌아오면 전달된다.
- **쿠폰 확정이 거절된 경우:** 예약 때 받은 할인액을 그대로 쓰므로 드물다. 할인액이 달라 최종 거절되면 주문을 보류하고 보상 작업이 승인을 취소한다. 사용이 예약 상태가 아니라는 거절은 경보 로그(ALERT)만 남긴다.
- **보류 주문의 취소:** 보상 작업(기본 10초 간격)이 취소 요청과 멱등키를 먼저 커밋하고, 다음 트랜잭션에서 주문 행을 다시 잠가 PG 취소를 확인한 뒤 주문 취소·재고 반환·쿠폰 해제 명령을 함께 커밋한다. 응답을 잃으면 보류가 남고 다음 주기에 같은 키로 다시 요청한다. 14일이 지나면 재전송을 멈추고 ALERT 로그로 사람이 확인한다.

## 관련 자료

- [주문서 설계와 재고 동시성 제어](checkout-and-inventory.md)
- [결제 승인 응답 유실과 복구 전략](payment-approval-recovery.md)
- [Enterprise Integration Patterns: Compensating Action](https://www.enterpriseintegrationpatterns.com/patterns/conversation/CompensatingAction.html)
- [토스 SLASH 24: 보상 트랜잭션으로 분산 환경에서도 안전하게 환전하기](https://www.youtube.com/watch?v=xpwRTu47fqY)
