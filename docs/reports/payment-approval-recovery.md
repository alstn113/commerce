# 결제 승인 응답 유실과 복구 전략

## 목차

- [승인 기록과 PG 호출의 분리](#승인-기록과-pg-호출의-분리)
- [조회 결과에 따른 판단](#조회-결과에-따른-판단)
- [기한 이후의 복구](#기한-이후의-복구)

고객이 20,000원 상품에 3,000원 쿠폰을 써서 17,000원을 결제한다. 결제대행사(PG)에는 승인 요청이 도착했지만 쇼핑몰에는 응답이 오지 않는다. 이미 카드 승인이 끝난 상태라면 고객에게 다시 결제를 요청할 때 중복 청구가 생길 수 있다.

쇼핑몰은 PG 호출 전에 저장한 결제 키로 거래를 조회한다. 조회에 실패하면 결과를 미확인으로 남긴다. PG가 아직 승인을 마치지 않았거나 거래를 찾지 못했다고 답하면 주문과 결제 시도의 상태, 이행 기한을 보고 재요청 여부를 정한다. 이행 기한이 지나서야 승인을 확인하면 남은 승인 금액을 취소한다.

## 승인 기록과 PG 호출의 분리

PG가 17,000원을 승인한 직후 주문 서버가 멈췄다고 가정한다. 성공 응답을 받은 뒤에만 승인 요청 기록을 남기면 서버를 재시작해도 어느 결제 시도를 조회해야 할지 알기 어렵다. PG 응답을 기다리는 동안 주문 DB 트랜잭션을 열어 두면 다른 작업이 연결과 잠금을 기다려야 한다. 이렇게 해도 DB 롤백으로 PG 승인까지 되돌릴 수는 없다.

승인 API는 PG 호출 전에 **결제 시도에 결제 키를 저장하고 진행 중 상태를 커밋**한다. 이 기록은 PG에 요청을 보내기 전에 서버가 멈춰도, 승인이 끝난 뒤 응답을 잃어도 남는다. 복구 작업은 저장된 결제 키로 PG에 처리 결과를 조회한다.

[주문 한 건의 결제 흐름](order-payment-and-compensation.md)에서 고객은 재고 확보와 쿠폰 예약을 마친 뒤 카드를 인증하고 PG에서 결제 키를 받는다. 쇼핑몰 주문 번호는 구매 한 건을, 결제 시도 ID는 그 주문에서 한 번의 결제 시도를 가리킨다. 카드가 거절돼 다른 카드로 다시 결제하면 주문 번호는 유지하고 결제 시도 ID는 새로 만든다.

```mermaid
erDiagram
    direction LR
    orders ||..o{ payment_attempts : "주문 ID로 연결"
    orders {
        bigint id PK
    }
    payment_attempts {
        string id PK "결제 시도 ID"
        bigint order_id
        string payment_key "PG 조회 키"
    }
```

PG에 승인을 요청할 때는 결제 시도 ID를 PG의 주문 식별자와 멱등키로 함께 쓴다. 같은 승인을 재전송할 때도 이 ID를 유지한다. 진행 중인 시도의 승인 여부를 조회할 때는 PG가 발급한 결제 키를 쓴다.

```mermaid
---
config:
  themeCSS: |
    line.actor-line { stroke: #94a3b8; stroke-width: 1px; opacity: 0.7; }
    rect.labelBox, rect.note { fill: rgba(100,116,139,0.10); stroke: #94a3b8; }
    rect.note { filter: none; }
    .loopLine { stroke: #94a3b8; }
    text.actor, text.actor tspan { fill: #1e293b !important; }
    rect.actor[name="C"] { fill: #ffedd5 !important; stroke: #ea580c !important; stroke-width: 1.5px; }
    rect.actor[name="O"] { fill: #dcfce7 !important; stroke: #16a34a !important; stroke-width: 1.5px; }
    rect.actor[name="DB"] { fill: #dbeafe !important; stroke: #3b82f6 !important; stroke-width: 1.5px; }
    rect.actor[name="PG"] { fill: #f3e8ff !important; stroke: #9333ea !important; stroke-width: 1.5px; stroke-dasharray: 4 2; }
    rect.activation0, rect.activation1, rect.activation2 { fill: #fbcfe8 !important; stroke: #a23a67 !important; }
---
sequenceDiagram
    participant C as 고객
    participant O as 주문 API
    participant DB as 주문 DB<br/>(MySQL)
    participant PG as PG사
    C->>O: 17,000원 승인 요청
    activate O
    O->>DB: 주문과 결제 시도를 승인 진행 중으로 변경
    DB-->>O: 커밋
    deactivate O
    Note over O: 주문이 아직 결제 가능한지 확인
    activate O
    O->>DB: 주문 상태와 기한 재확인
    DB-->>O: 확인 트랜잭션 종료
    deactivate O
    break 주문 이행 기한이 지나면 PG 호출 생략
        O-->>C: 주문 만료 응답
    end
    O->>PG: 결제 시도 ID와 멱등키로 승인 요청
    alt 승인 성공 응답
        PG-->>O: 승인 완료
        activate O
        O->>DB: 승인 결과와 후속 이벤트 저장
        DB-->>O: 커밋
        deactivate O
    else 응답 유실
        activate O
        O->>DB: 승인 결과 미확인 저장
        DB-->>O: 커밋
        deactivate O
        O-->>C: 처리 중
    end
```

주문 API의 세로 막대는 DB 트랜잭션을 연 구간이다. 진행 중 상태를 커밋한 뒤 주문 상태와 이행 기한을 다시 확인한다. 이 확인까지 끝나면 트랜잭션 밖에서 PG를 호출하고 응답은 별도 트랜잭션에서 반영한다.

결과를 바로 알려 줄 수 없으면 고객 화면에 처리 중으로 표시한다. 응답을 받기 전에 연결이 끊겨도 고객은 같은 주문의 상태를 조회할 수 있다.

## 조회 결과에 따른 판단

승인 API는 응답을 잃은 자리에서 바로 재전송하지 않는다. 복구 작업이 진행 중이거나 미확인 상태로 오래 남은 결제 시도를 찾아 저장된 결제 키로 PG에 조회한다.

```mermaid
---
config:
  themeCSS: |
    line.actor-line { stroke: #94a3b8; }
    rect.actor[name="R"] { fill: #dcfce7 !important; stroke: #16a34a !important; }
    rect.actor[name="DB"] { fill: #dbeafe !important; stroke: #3b82f6 !important; }
    rect.actor[name="PG"] { fill: #f3e8ff !important; stroke: #9333ea !important; stroke-dasharray: 4 2; }
---
sequenceDiagram
    participant R as 복구 작업
    participant DB as 주문 DB
    participant PG as PG사
    R->>DB: 오래된 승인 시도와 결제 키 읽기
    R->>PG: 같은 결제 시도의 결과 조회
    alt 승인 확인
        PG-->>R: 승인 금액과 상태
        R->>DB: 금액과 주문 기한 확인 후 결과 반영
    else 미완료 또는 거래 없음
        PG-->>R: 승인 미확정
        opt 기한 및 시도 상태상 승인 전송 가능
            R->>PG: 원래 멱등키로 승인 요청
            PG-->>R: 승인 요청 결과
            R->>DB: 확인한 결과 반영
        end
    else 조회 실패
        Note over R,PG: 미확인 상태 유지
    end
```

승인을 다시 보낼지 판단할 때는 PG가 거래를 찾지 못했다고 답한 경우와 조회 자체가 실패한 경우를 구분한다.

- **승인 확인.** PG가 돌려준 식별자가 저장한 값과 같고 승인액이 17,000원이며 취소된 금액이 없으면 주문 이행 기한을 확인한다. 기한 안이면 주문을 결제 완료로 바꾸고 쿠폰 확정을 요청한다.
- **승인 미완료.** PG가 준비 중·처리 중으로 응답하거나 해당 결제를 찾지 못하면 주문과 결제 시도의 상태, 이행 기한을 확인한 뒤 같은 멱등키로 재시도할 수 있다.
- **조회 실패.** 연결 오류나 응답 유실로 PG 상태를 읽지 못하면 승인을 다시 보내지 않고 미확인 상태를 유지한다.
- **기록 불일치.** PG가 돌려준 식별자나 금액이 저장된 결제 시도와 다르면 자동으로 승인하지 않는다.
- **실패 확인.** 승인 거절이나 인증 만료가 확정되면 해당 결제 시도를 끝내고 쿠폰 해제를 요청한다. 결제 시작 기한 안이라면 고객이 다른 카드로 다시 결제를 시작할 수 있다.

웹훅은 알려진 결제 시도를 PG에서 다시 조회하는 계기다. 주문에는 웹훅 본문의 상태 대신 PG에서 다시 읽은 결제 상태를 반영한다. 현재 웹훅 서명 검증은 구현하지 않았다. PG 재조회로 확인할 수 있는 것은 결제 상태까지다. 웹훅 발신자 확인과 위조 요청으로 재조회가 반복되는 일을 방지하려면 별도의 보호가 필요하다.

**결제 승인 응답을 잃고 주문 서버를 재시작해도 웹훅 없이 결제와 쿠폰 사용을 확정했다.** 모의 PG가 승인을 기록한 뒤 응답을 끊었다. 서버를 재시작하기 전까지 주문은 승인 진행 중이었고 쿠폰은 예약 상태였다. 재시작한 서버가 PG에서 승인을 확인한 뒤 결제 알림은 한 건만 남았다.

통합 테스트에서는 연결이 끊긴 시점을 달리했다. PG가 승인한 뒤 응답만 잃었을 때는 조회로 복구해 승인 호출이 한 번에 그쳤다. 요청이 PG에 닿기 전에 끊겼을 때는 같은 멱등키로 다시 요청해 결제를 마쳤다.

주문 DB는 주문 상태와 후속 이벤트를 함께 커밋하지만 재조회가 끝나기 전까지는 PG에 남은 승인과 주문 상태가 다를 수 있다. 승인을 다시 보낼 때 중복 결제를 막으려면 PG가 동일한 멱등키를 같은 요청으로 처리해야 한다.

## 기한 이후의 복구

응답을 잃자마자 재고를 반환하면 마지막 한 장을 다른 고객에게 판 뒤에야 첫 고객의 승인을 확인할 수 있다. PG의 답을 기한 없이 기다리면 다른 고객은 그 재고를 살 수 없고 첫 고객도 예약한 쿠폰을 다른 결제에 쓸 수 없다.

12:00에 재고를 확보하고 12:14에 승인 응답을 잃었다고 가정한다. 결제 시작 기한인 **12:15**가 지나면 새 결제를 시작할 수 없다. 주문 이행 기한인 **12:30**까지는 재고와 쿠폰을 유지하며 진행 중인 승인을 확인한다. 이행 기한이 지나면 주문을 종료하면서 재고를 반환하고, 쿠폰 해제 요청과 결제 복구 작업을 기록한다.

결제 시작 기한 15분과 주문 이행 기한 30분은 프로젝트에서 정한 정책값이다. 고객이 카드를 인증하거나 다시 시도할 시간과 이미 보낸 승인을 확인할 시간을 구분하되 두 기한 모두 재고를 확보한 시각부터 센다. 운영 데이터로 기한을 조정하려면 고객이 승인 요청을 보내기까지 걸리는 시간, 미확인 승인 해소 시간, 재고 점유로 다른 주문이 막힌 정도를 함께 본다. [주문 이행 기한 설계](../adr/0002-payment-result-unknown.md#재고를-확보한-시각과-결제-준비-기한)

```mermaid
flowchart LR
    %% 보고서에서 역할 색을 지정함
    A["12:14 응답 유실<br/>승인 결과 미확인"] --> B["12:30까지 PG 조회<br/>재고와 쿠폰 유지"]
    B -->|"기한 내 승인 확인"| C["주문 결제 완료<br/>쿠폰 사용 확정"]
    B -->|"기한 만료"| D["주문 종료<br/>재고 반환과 쿠폰 해제 요청"]
    D --> E["별도 복구 작업<br/>같은 결제 시도를 PG에서 조회"]
    E -->|"늦은 승인 확인"| F["남은 승인 금액 취소"]
    E -->|"조회 실패"| G["복구 작업 유지"]

    classDef service fill:#dcfce7,color:#14532d,stroke:#16a34a,stroke-width:1.5px
    class A,B,C,D,E,F,G service
```

승인 반영과 만료 처리는 같은 주문 행을 잠그고 기한을 판단한다. 위 예에서 만료 작업이 늦게 실행돼도 12:30 이후에 확인한 승인으로는 주문을 결제 완료로 바꾸지 않는다. 재고는 주문 종료를 커밋할 때 풀리고 쿠폰은 쿠폰 서비스가 해제 요청을 처리해야 다시 쓸 수 있다.

주문이 닫힌 것을 확인하면 새 승인을 시작하지 않는다. 다만 주문 상태를 마지막으로 확인한 뒤 PG에 요청을 보내기 전에 주문이 만료될 수 있다. 이미 보낸 요청을 PG가 뒤늦게 승인할 수도 있다. 별도 복구 작업은 PG에 거래가 없거나 아직 승인 전이라고 나와도 조회를 계속한다.

늦은 승인을 확인하면 취소 요청과 멱등키를 먼저 기록한 뒤 승인 잔액을 취소한다. 복구 작업은 최종 실패나 전액 취소를 확인해야 끝난다. PG가 끝내 결과를 주지 않으면 재고를 반환한 뒤에도 작업이 남으므로 운영에서는 가장 오래 기다린 건을 따로 확인해야 한다.

모의 PG의 승인 응답을 보류한 채 주문을 먼저 만료시켰다. 뒤늦게 응답이 도착해도 결제 완료 이벤트는 생기지 않았다.

별도 실행에서는 20,000원 주문을 먼저 종료한 뒤 늦은 승인을 확인했다. PG에 취소가 반영된 직후 응답까지 끊었지만 다음 PG 조회에서 취소 완료를 확인했다. 이미 정상 완료된 거래의 장부 차이는 [PG 거래 대사](payment-reconciliation.md)가 별도로 찾는다.

[GitHub 실험 브랜치](https://github.com/alstn113/commerce/tree/experiment/payment-approval-recovery) · [재현 방법](https://github.com/alstn113/commerce/blob/experiment/payment-approval-recovery/docs/experiments/payment-approval-recovery.md#%EC%8B%A4%ED%96%89) · [실행 결과](https://github.com/alstn113/commerce/blob/experiment/payment-approval-recovery/docs/experiments/payment-approval-recovery.md#%EA%B2%B0%EA%B3%BC)

실제 PG의 응답 지연과 웹훅 도착 순서, 재고와 쿠폰이 반환되기까지 걸리는 운영 시간은 측정하지 않았다. 운영에서는 승인 미확인 건수와 경과 시간, PG 조회 실패율, 주문 종료 뒤 취소가 지연된 건수를 함께 본다.
