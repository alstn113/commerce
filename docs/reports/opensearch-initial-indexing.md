# OpenSearch 초기 색인과 변경 이벤트 동기화

## 목차

- [처음 검색에 연결하는 과정](#처음-검색에-연결하는-과정)
- [적재 중 바뀐 가격의 반영](#적재-중-바뀐-가격의-반영)

기존 쇼핑몰에 OpenSearch 검색을 처음 붙인다고 가정한다. 주문 DB에는 이미 상품이 있지만 OpenSearch에는 검색할 문서가 없다. Kafka에 남은 최근 변경 이벤트만 읽으면 오랫동안 바뀌지 않은 상품이 빠질 수 있다. 반대로 주문 DB를 한 번만 훑으면 이미 읽은 상품의 가격이 적재 도중 바뀌어도 알 수 없다. 카탈로그 서비스는 주문 서비스에서 상품 전체를 읽어 색인을 만든 뒤 Kafka에 쌓인 변경을 반영한다.

첫 적재가 끝날 때까지 인덱스는 공개하지 않는다. 시험에서 두 번째 페이지 조회에 실패하자 첫 페이지만 담긴 인덱스에는 검색 별칭이 붙지 않았다.

전체 상품을 적재해도 변경 이벤트가 반영되기 전까지는 검색 문서의 가격이 주문 DB와 다를 수 있다. 고객이 결제하기를 누르면 주문 서비스가 주문 DB의 가격을 다시 확인한다. [주문서와 가격 확인](checkout-and-inventory.md#주문서에서-주문으로)

## 처음 검색에 연결하는 과정

인덱스는 OpenSearch가 검색에 쓰는 상품 문서의 모음이다. **별칭**은 실제 인덱스 이름이 달라져도 검색이나 색인에 쓰는 고정 이름이다. 카탈로그 서비스는 첫 적재에 쓸 인덱스를 만들되 검색·쓰기 별칭은 아직 연결하지 않는다.

상품과 SKU의 원본은 주문 서비스가 관리한다. 주문을 만들 때 상품의 판매 상태와 SKU의 가격·재고를 주문 DB에서 함께 확인하기 위해서다. 카탈로그 서비스는 주문 서비스에서 검색에 필요한 값을 상품 번호 순으로 나눠 읽는다. 한 페이지를 읽으면 마지막 상품 번호 다음부터 이어서 조회한다.

```mermaid
flowchart LR
    %% 보고서에서 역할 색을 지정함
    O["주문 서비스<br/>주문 DB(MySQL)"]
    O -->|"상품 스냅샷을 페이지 단위로 읽음"| B["카탈로그<br/>초기 적재 작업"]
    O -->|"아웃박스에서 변경 발행"| K["Kafka"]
    K --> W["카탈로그<br/>색인 컨슈머"]
    B -->|"스냅샷 색인"| I["OpenSearch<br/>첫 작업 인덱스"]
    B -->|"적재 검사 뒤 공개"| A["검색·쓰기 별칭"]
    W -->|"쓰기 별칭이 열린 뒤 변경 반영"| A
    A --> I

    classDef service fill:#dcfce7,color:#14532d,stroke:#16a34a,stroke-width:1.5px
    classDef infra fill:#dbeafe,color:#1e3a8a,stroke:#3b82f6,stroke-width:1.5px
    class O,B,W service
    class K,I,A infra
```

두 번째 페이지에서 조회가 실패했는데 첫 페이지만 담긴 인덱스를 공개하면 고객은 나머지 페이지의 상품을 찾을 수 없다. 카탈로그 서비스는 마지막 페이지까지 읽고 인덱스의 문서 수가 스캔한 상품 수 이상인지 확인한 뒤에만 별칭을 연결한다. 검색 별칭이 없는 동안에는 주문 서비스의 DB 검색 경로로 조회할 수 있다.

적재에 실패하면 작업 인덱스를 버리고 다음 실행에서 처음부터 다시 읽는다. 진행 위치를 따로 저장할 필요가 없지만 마지막 페이지에서 실패해도 전체를 다시 적재해야 한다.

시험에서는 상품 101개를 한 페이지에 최대 100개씩 읽도록 준비하고 두 번째 페이지에서 오류를 냈다. 검색 별칭은 열리지 않았다. 오류를 없앤 뒤 재실행하자 첫 페이지부터 읽어 마지막 상품까지 적재했다. 대량 적재를 재시작할 때 드는 시간은 측정하지 않았다.

문서 수가 맞아도 각 상품의 가격이 최신인지는 알 수 없다. 별칭을 연결하는 순간에도 주문 서비스가 아직 발행하지 않은 변경이나 Kafka에서 적용을 기다리는 이벤트가 남을 수 있다.

## 적재 중 바뀐 가격의 반영

첫 페이지에서 텀블러 가격을 **25,000원**(v3)으로 읽은 직후, 가격이 **20,000원**(v4)으로 내렸다고 가정한다. 색인 컨슈머가 변경을 쓸 곳이 없는 상태에서 Kafka에 처리 완료를 기록하면 첫 페이지의 옛 가격이 그대로 남을 수 있다. 컨슈머는 쓰기 별칭이 생길 때까지 처리를 재시도한 뒤 새 가격을 반영한다. OpenSearch의 외부 버전 관리는 상품 원본의 버전을 비교해 늦게 들어온 v3이 v4를 덮어쓰지 못하게 한다.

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
    rect.actor[name="B"], rect.actor[name="W"] { fill: #dcfce7 !important; stroke: #16a34a !important; stroke-width: 1.5px; }
    rect.actor[name="K"], rect.actor[name="S"] { fill: #dbeafe !important; stroke: #3b82f6 !important; stroke-width: 1.5px; }
---
sequenceDiagram
    participant O as 주문 서비스
    participant B as 초기 적재 작업
    participant W as 색인 컨슈머
    participant K as Kafka
    participant S as OpenSearch
    B->>O: 첫 페이지 조회
    O-->>B: 텀블러 25,000원 v3
    B->>S: 작업 인덱스에 v3 저장
    O->>K: 가격 변경 20,000원 v4 발행
    K->>W: 상품 변경 전달
    Note over W,S: 쓰기 별칭 전에는 변경 반영을 재시도
    B->>S: 나머지 상품 적재 후 별칭 연결
    W->>S: 텀블러 v4 반영
```

별칭이 열린 직후에도 텀블러 문서에 25,000원이 남아 있다면 OpenSearch는 22,000원 이하의 상품을 찾을 때 텀블러를 후보에서 제외한다. v4가 반영돼야 같은 조건으로 텀블러를 찾을 수 있다.

실제 시험에서는 **첫 색인을 시작하기 전에 25,000원에서 20,000원으로 바뀌는 이벤트를 Kafka에 보냈다.** 초기 적재에는 25,000원인 상품을 사용하고 별칭을 연결한 뒤에 모의 주문 서비스의 가격도 새 값으로 바꿨다. 22,000원 이하로 검색하자 해당 상품이 20,000원으로 나왔다. 검색은 OpenSearch가 처리했고 주문 서비스의 DB 검색으로 우회하지 않았다.

이렇게 별칭을 연결하기 전에 도착한 변경이 반영되는지는 확인했지만 그림처럼 적재 도중 원본을 수정하지는 않았다. 별도의 색인 검증에서는 먼저 버전 3을 기록하고 뒤늦게 버전 2를 보냈을 때 버전 3의 가격이 유지됐다. [버전이 뒤바뀐 경우의 검증](../../services/catalog/boot/src/integrationTest/kotlin/com/commerce/catalog/indexing/application/ProductIndexingIT.kt)

[GitHub 실험 브랜치](https://github.com/alstn113/commerce/tree/experiment/catalog-initial-indexing) · [재현 방법](https://github.com/alstn113/commerce/blob/experiment/catalog-initial-indexing/docs/experiments/catalog-initial-indexing.md#%EC%8B%A4%ED%96%89) · [실행 결과](https://github.com/alstn113/commerce/blob/experiment/catalog-initial-indexing/docs/experiments/catalog-initial-indexing.md#%EA%B2%B0%EA%B3%BC)

첫 색인과 달리 재색인에서는 검색에 쓰는 기존 인덱스가 있다. 교체할 인덱스를 만드는 동안에도 기존 인덱스에 변경을 계속 쓰고 새 인덱스에도 같은 변경을 반영한다.

[주문 알림 보고서](notification-dispatch.md)에서는 같은 주문 이벤트를 다시 받아도 발송 작업이 중복으로 생기지 않도록 이벤트 ID를 기록한다. 상품 색인에서는 같은 이벤트를 거르는 것만으로는 부족하다. 서로 다른 가격 변경이 순서대로 도착한다는 보장이 없기 때문이다. 이때는 문서에 저장한 상품 버전으로 어느 가격이 더 최신인지 판단한다.

상품 수가 적은 환경에서 최종 가격과 검색 경로를 확인했다. 변경된 가격이 고객 검색에 보이기까지 걸리는 시간과 전체 초기 적재의 처리량은 측정하지 않았다. 운영에서는 초기 적재 시간, 인덱싱 오류율, 가장 오래 반영되지 않은 상품 변경의 경과 시간을 본다. Kafka lag와 상품 아웃박스 대기를 함께 봐야 변경이 어느 단계에서 멈췄는지 알 수 있다.
