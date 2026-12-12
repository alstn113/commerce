# 결제 승인 응답 유실과 복구 전략

## 목차

- [승인 기록과 PG 호출의 분리](#승인-기록과-pg-호출의-분리)
- [조회 결과에 따른 판단](#조회-결과에-따른-판단)
- [기한 이후의 복구](#기한-이후의-복구)

고객이 20,000원짜리 상품에 3,000원 쿠폰을 써서 17,000원을 결제했습니다. 주문 서버는 결제대행사(PG)에서 카드 승인 응답을 받지 못했습니다. 요청이 PG에 닿지 않았을 수도 있고, PG가 이미 승인한 뒤 응답만 끊겼을 수도 있습니다. 이때 고객에게 새 결제를 요청하면 같은 주문에 두 번 청구할 위험이 있습니다.

주문 서버는 먼저 **원래 결제 키로 PG 기록을 조회합니다.** 조회에 실패하면 재전송을 보류합니다. 기한 안에 전액 승인을 확인하면 주문을 완료하고, 기한이 지나 확인한 승인은 남은 금액을 취소합니다.

## 승인 기록과 PG 호출의 분리

승인 요청을 보내기 전에 결제 키와 진행 상태를 주문 DB에 저장합니다. 전송 직전이나 응답을 받기 전에 서버가 멈춰도 복구 작업이 조회할 키가 남습니다. PG 응답을 기다리는 동안에는 DB 연결과 행 잠금을 점유하지 않습니다.

한 주문에서 카드를 바꿔 결제를 다시 시작하면 주문 번호는 유지하고 결제 시도 ID를 새로 만듭니다. 고객은 각 시도에서 인증을 마친 뒤 PG가 발급한 결제 키를 주문 서버에 보냅니다.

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

PG 주문 번호와 승인 멱등키에는 모두 결제 시도 ID를 넣습니다. 복구 작업이 같은 승인을 다시 보낼 때도 결제 키, 시도 ID, 금액을 그대로 씁니다.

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
    O->>DB: 소유자·시도·금액·기한 확인 후 결제 키와 PAYING 저장
    DB-->>O: 커밋
    deactivate O
    O->>PG: 결제 시도 ID와 멱등키로 승인 요청
    alt 승인 성공 응답
        PG-->>O: 승인 완료
        activate O
        O->>DB: 활성 시도와 기한 확인 후 승인 또는 만료·보상 기록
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

주문 API의 세로 막대는 DB 트랜잭션을 나타냅니다. 첫 트랜잭션에서 주문과 결제 시도를 차례로 잠급니다. 소유자와 시도 소속, 준비 상태, 금액, 결제 시작 기한과 주문 이행 기한을 확인합니다. 진행 상태를 커밋하면 곧바로 PG를 호출합니다. 전송 직전에 다시 잠가도 잠금을 푼 사이에 주문이 만료될 수 있습니다. 그래서 결과를 저장할 때 다시 잠그고 활성 시도와 기한을 확인합니다.

응답이 불명확하면 주문은 `PAYING`, 결제 시도는 `UNKNOWN`으로 남습니다. 고객은 기존 주문의 상태를 조회할 수 있습니다.

## 조회 결과에 따른 판단

마지막 갱신 후 **결제 시도가 `PAYING`이면 90초, `UNKNOWN`이면 1분**이 지나야 복구 대상이 됩니다. 전자는 최초 호출이 진행 중일 수 있어 더 기다립니다. DB에서 두 조건을 적용한 뒤 오래된 순으로 후보를 읽습니다. 다른 작업이 그사이 상태나 갱신 시각을 바꿨다면 해당 후보를 건너뜁니다.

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
    R->>DB: 상태와 갱신 시각이 같은 시도만 선점
    R->>PG: 선점한 결제 시도의 결과 조회
    alt 승인 확인
        PG-->>R: 승인 금액과 상태
        R->>DB: 금액과 주문 기한 확인 후 결과 반영
    else 미완료 또는 거래 없음
        PG-->>R: 승인 미확정
        R->>DB: 주문·활성 시도와 재전송 기한 확인
        opt 재전송 가능
            R->>PG: 원래 멱등키로 승인 요청
            PG-->>R: 승인 요청 결과
            R->>DB: 확인한 결과 반영
        end
    else 조회 실패
        Note over R,PG: 미확인 상태 유지
    end
```

| PG에서 확인한 내용 | 주문 서버의 처리 |
|---|---|
| 결제 키와 시도 ID가 일치하고 17,000원 전액 승인, 취소 없음 | 이행 기한 안이면 결제 완료와 쿠폰 확정 요청을 함께 저장합니다. |
| 준비 중·처리 중 또는 조회 404 `NOT_FOUND_PAYMENT` | 재전송 가능 시간을 확인합니다. 주문과 시도를 잠가 진행 상태와 활성 시도, 이행 기한을 확인한 뒤 같은 키로만 다시 요청합니다. |
| 조회 실패, 그 밖의 조회 404, 식별자·금액 불일치, 취소 이력 | 자동 승인과 재전송을 보류합니다. |
| 승인 요청에 409 처리 중 | 실패로 확정하지 않고 다음 조회를 기다립니다. |
| 이미 처리한 요청(400 또는 409 `ALREADY_PROCESSED_PAYMENT`) | 즉시 한 번 조회해 일치하는 전액 승인만 반영합니다. |
| 명시적 카드 거절, 승인 요청에 404 `NOT_FOUND_PAYMENT_SESSION`, 조회에서 최종 실패·만료 확인 | 기한 안이면 주문을 결제 대기로 돌리고 쿠폰 해제를 요청합니다. |

웹훅을 받으면 PG에 다시 조회합니다. 웹훅 본문만으로 상태를 바꾸지 않습니다. 현재 발신자 서명을 검증하지 않아 위조 요청도 PG 조회를 유발할 수 있습니다.

### 재전송을 멈추는 시각

PG의 [인증 유효기간](https://docs.tosspayments.com/reference/using-api/webhook-events)은 인증 후 10분입니다. 주문 서버는 인증 완료 시각을 받지 않습니다. 결제 시도를 12:10에 만들고 12:14에 인증했다면 서버는 12:20부터 재전송을 멈춥니다. PG가 허용할 수 있는 마지막 4분을 포기하는 보수적인 기준입니다. 이 기준은 복구 작업에만 적용합니다. 실제 만료 여부는 PG가 판단합니다.

첫 호출과 재전송이 겹칠 수 있어 같은 멱등키가 필요합니다. PG가 오류를 반복해서 돌려줘도 키를 바꾸지 않습니다. 승인 결과를 반영할 때 주문을 잠그므로 같은 승인 결과가 두 번 도착해도 결제 완료 사건과 쿠폰 확정 명령은 한 번만 기록합니다.

## 기한 이후의 복구

기본 설정에서 12:00에 재고를 확보했다면 12:15 직전까지 새 결제를 시작할 수 있습니다. 진행 중인 결제는 재전송을 멈춘 뒤에도 계속 조회합니다. 12:30에 주문 이행 기한이 끝나면 주문을 닫고 재고를 반환하며 쿠폰 해제 요청과 결제 확인 작업을 함께 기록합니다. 실제 재판매는 만료 작업이 재고 반환을 커밋한 뒤 가능합니다. 쿠폰은 해제 명령을 처리한 뒤에도 자체 사용 기한이 남아 있어야 다시 쓸 수 있습니다. 15분과 30분은 카드 변경 기회와 마지막 재고의 점유 시간을 절충한 설정값입니다. 실제 운영에서 조정하려면 재결제 성공 건수와 기한 뒤 취소한 승인 금액을 함께 봅니다.

```mermaid
flowchart LR
    %% 보고서에서 역할 색을 지정함
    A["12:14 응답 유실<br/>승인 결과 미확인"] --> B["12:30까지 PG 조회<br/>재고와 쿠폰 유지"]
    B -->|"기한 내 승인 확인"| C["주문 결제 완료<br/>쿠폰 사용 확정"]
    B -->|"기한 만료"| D["주문 종료<br/>재고 반환과 쿠폰 해제 요청"]
    D --> E["별도 복구 작업<br/>같은 결제 시도를 PG에서 조회"]
    E -->|"늦은 승인 확인"| F["PG 잔액과 기존 취소 요청 비교"]
    F -->|"신규 또는 일치"| I["남은 금액 취소"]
    F -->|"기존 취소 요청과 잔액 불일치"| H["추가 취소 보류 · 거래 내역 대조"]
    E -->|"조회 실패"| G["복구 작업 유지"]

    classDef service fill:#dcfce7,color:#14532d,stroke:#16a34a,stroke-width:1.5px
    class A,B,C,D,E,F,G,H,I service
```

최초 승인 시작을 커밋한 직후 주문이 만료될 수도 있습니다. 결과를 반영할 때 이미 만료됐거나 이행 기한에 도달했다면 주문을 완료하지 않습니다. 늦은 승인 기록을 남기고 별도 작업에서 PG 잔액을 확인합니다. 승인 잔액은 `void:<시도 ID>`로 취소합니다. 취소 응답을 잃어도 다음 조회에서 전액 취소가 확인되면 작업을 끝냅니다.

종료 주문에서 PG가 계속 거래를 찾지 못하면 재조회 간격을 90초에서 10분, 이후 1시간으로 늘립니다. 여섯 번째 미발견부터 담당자 확인 대상으로 남기고 자동 조회도 이어갑니다. 이렇게 하면 오래된 건이 매번 조회 자리를 차지하는 일을 줄이면서 늦은 승인도 찾을 수 있습니다. 최종 실패 또는 전액 취소를 확인해야 끝납니다. 운영에서는 미확인 건수와 가장 오래된 건의 대기 시간, 늦은 승인 중 취소하지 못한 금액을 함께 확인합니다.

20,000원을 취소하려던 주문에서 PG에 별도로 5,000원이 취소됐다면 잔액은 15,000원입니다. 이 상황을 재현해 워커를 두 번 실행했습니다. 추가 취소 요청은 없었고, 복구 기록에 15,000원과 확인 시각이 남았습니다. 담당자는 결제 시도 ID로 PG 취소 내역을 대조할 수 있습니다. 주기적 거래 대사는 돈의 차이를 찾습니다. 쿠폰만 계속 예약돼 있는 경우는 해제 명령의 처리 상태를 따로 확인합니다.

## 검증 범위

아래 실험 브랜치에서는 모의 PG가 승인을 기록한 뒤 응답을 끊고 주문 서버를 재시작했습니다. 웹훅 없이 결제와 쿠폰 사용을 확정했고 결제 알림은 한 건이었습니다. 당시 실험 결과로 현재 설정의 처리 시간이나 실제 PG의 오류 캐시 동작을 판단할 수는 없습니다. 현재 구현의 경계 조건과 검증 방법은 [ADR 0002](../adr/0002-payment-result-unknown.md#검증)에 정리했습니다.

## 관련 자료

- [주문·결제의 분산 트랜잭션과 보상 처리](order-payment-and-compensation.md)
- [주문 이행 기한 설계](../adr/0002-payment-result-unknown.md#재고를-확보한-시각과-결제-준비-기한)
- [PG 거래 대사를 통한 승인·취소 불일치 탐지](payment-reconciliation.md)
- [실험 재현 방법과 실행 결과](https://github.com/alstn113/commerce/blob/experiment/payment-approval-recovery/docs/experiments/payment-approval-recovery.md)
