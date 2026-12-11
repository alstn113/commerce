# PG 거래 대사를 통한 승인·취소 불일치 탐지

## 목차

- [최근 승인과 취소 내역의 비교](#최근-승인과-취소-내역의-비교)
- [차이를 발견한 뒤의 처리](#차이를-발견한-뒤의-처리)
- [정산 자료가 일부만 먼저 도착했을 때](#정산-자료가-일부만-먼저-도착했을-때)

월요일에 고객이 10,000원짜리 상품 두 개를 결제했다. 이후 상담 담당자가 PG 관리자 화면에서 10,000원을 부분 취소했다고 가정한다. PG에는 순액 10,000원이 남지만 주문 DB에는 20,000원 결제와 취소 0원이 남는다. **대사**는 이렇게 따로 기록된 두 장부를 비교해 차이를 찾는 작업이다.

## 최근 승인과 취소 내역의 비교

```mermaid
---
config:
  themeCSS: |
    line.actor-line { stroke: #94a3b8; stroke-width: 1px; opacity: 0.7; }
    rect.labelBox, rect.note { fill: rgba(100,116,139,0.10); stroke: #94a3b8; }
    rect.note { filter: none; }
    .loopLine { stroke: #94a3b8; }
    text.actor, text.actor tspan { fill: #1e293b !important; }
    rect.actor[name="R"] { fill: #dcfce7 !important; stroke: #16a34a !important; stroke-width: 1.5px; }
    rect.actor[name="DB"] { fill: #dbeafe !important; stroke: #3b82f6 !important; stroke-width: 1.5px; }
    rect.actor[name="PG"] { fill: #f3e8ff !important; stroke: #9333ea !important; stroke-width: 1.5px; stroke-dasharray: 4 2; }
---
sequenceDiagram
    participant R as 거래 대사
    participant DB as 주문 DB<br/>(MySQL)
    participant PG as PG사
    R->>PG: 최근 구간의 승인·취소 목록 조회
    PG-->>R: PG 거래 목록
    R->>DB: 결제 시도별 승인·취소 기록 조회
    DB-->>R: 쇼핑몰 거래 기록
    alt 승인 금액 일치, 취소 이력 없음
        Note over R: 목록에서 확인 완료
    else 금액 차이 또는 취소 이력
        R->>PG: 해당 결제 상세 조회
        PG-->>R: 승인액 2만원, 취소 누계 1만원
        R->>DB: 쇼핑몰 취소 누계 0원과의 차이 기록
    end
```

[승인 복구](payment-approval-recovery.md)는 승인 결과를 모르는 결제 시도를 PG에 다시 조회하는 작업이다. 월요일 결제는 이미 양쪽에 승인으로 기록돼 있다. 이후 PG에만 반영된 부분 취소는 거래 대사가 찾는다.

거래 대사는 이전 실행이 끝난 지 10분 뒤 최근 거래를 결제 시도별로 비교한다. 양쪽 승인 금액이 같고 취소가 없으면 거래 목록에서 확인을 마친다. 차이가 있거나 취소 이력이 있으면 PG 결제 상세를 읽는다. 양쪽에 승인 기록이 있으면 쇼핑몰의 승인 금액을 PG의 승인 금액과 대조하고, 쇼핑몰의 누적 취소 금액을 PG의 누적 취소 금액과 대조한다.

취소 누계로 비교하면 결제별 금액 차이를 찾을 수 있다. 개별 취소 내역이 달라도 합계가 같으면 이 비교에서는 차이가 드러나지 않는다.

평소에는 최근 두 시간의 거래를 읽어 앞선 실행의 조회 구간과 겹치게 한다. 조회 도중 실패한 회차는 완료로 기록하지 않는다. 조회가 밀리면 마지막으로 완료한 구간의 끝보다 두 시간 앞에서 다시 읽고, 완료된 회차가 없으면 최초 조회 구간을 참고한다. 모의 PG 조회를 실패시킨 뒤 세 시간 후에 재실행했을 때 빠졌던 승인을 찾아 이미 종료된 주문의 결제를 취소했다.

## 차이를 발견한 뒤의 처리

검증에서는 20,000원 결제를 승인한 뒤 PG 쪽에만 10,000원 부분 취소를 남겼다. 거래 대사는 쇼핑몰의 취소 누계 0원과 PG의 취소 누계 10,000원을 비교해 `CANCEL_MISMATCH`로 기록했다.

```mermaid
flowchart LR
    %% 보고서에서 역할 색을 지정함
    DB[("주문 DB<br/>승인 2만원 / 취소 0원")] --> R["거래 대사<br/>같은 결제 시도 비교"]
    PG["PG 거래 기록<br/>승인 2만원 / 취소 1만원"] --> R
    R --> D[("불일치 기록<br/>취소 1만원 차이")]
    classDef service fill:#dcfce7,color:#14532d,stroke:#16a34a,stroke-width:1.5px
    classDef infra fill:#dbeafe,color:#1e3a8a,stroke:#3b82f6,stroke-width:1.5px
    classDef external fill:#f3e8ff,color:#581c87,stroke:#9333ea,stroke-dasharray:4 2
    class R service
    class DB,D infra
    class PG external
```

이 사례에서는 승인 금액이 같아도 취소 누계를 따로 비교하면 차이가 드러난다. 10분은 대사 실행 사이의 대기 시간이다. 탐지 지연이나 처리량은 측정하지 않았다.

별도 검증에서는 쇼핑몰에만 승인이 남은 결제를 사람 확인 대상으로 기록했다. 이미 포기한 주문에 PG 승인만 남은 경우에는 남은 승인액을 취소했고, 대사를 다시 실행해도 같은 금액이 중복 취소되지 않았다.

부분 취소 금액만으로는 어떤 상품이 취소됐는지 알 수 없다. 두 상품의 가격이 같으면 어느 상품의 재고를 돌려놓을지, 쿠폰과 배송을 어떻게 처리할지도 별도 확인이 필요하다. 이 경우 대사는 결제 시도와 양쪽 금액을 남기고 주문 상태는 그대로 둔다. 현재는 DB와 로그에서 불일치를 확인한다. 운영에서는 발견한 불일치 가운데 아직 조치하지 않은 건수와 금액을 확인한다.

쇼핑몰에서 승인 결과를 기다리는 결제가 PG에서 승인된 경우에는 조건을 확인해 주문에 승인을 반영할 수 있다. 주문이 종료된 뒤 확인된 승인은 취소 경로에서 처리한다. [결제 승인 응답 유실과 복구 전략](payment-approval-recovery.md)

## 정산 자료가 일부만 먼저 도착했을 때

날짜별 결제 순액을 비교하는 정산 대사에서 모의 PG가 거래 두 건 중 한 건만 반환하자, 쇼핑몰은 빠진 한 건을 불일치로 기록하고 그날을 완료 처리했다. 누락된 정산 행이 도착한 뒤 해당 매출일은 자동으로 다시 비교되지 않았다. **날짜를 지정해 재실행하자 불일치가 1건에서 0건으로 줄었다.** 새 환경에서 세 번 반복해 같은 결과를 확인했다.

[GitHub 실험 브랜치](https://github.com/alstn113/commerce/tree/experiment/pg-settlement-reconciliation) · [재현 방법](https://github.com/alstn113/commerce/blob/experiment/pg-settlement-reconciliation/docs/experiments/pg-settlement-reconciliation.md#%EC%8B%A4%ED%96%89) · [실행 결과](https://github.com/alstn113/commerce/blob/experiment/pg-settlement-reconciliation/docs/experiments/pg-settlement-reconciliation.md#%EA%B2%B0%EA%B3%BC)
