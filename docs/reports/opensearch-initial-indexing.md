# OpenSearch 초기 색인과 변경 이벤트 동기화

## 목차

- [처음 검색에 연결하는 과정](#처음-검색에-연결하는-과정)
- [적재 중 바뀐 가격의 반영](#적재-중-바뀐-가격의-반영)

기존 쇼핑몰에 OpenSearch 검색을 처음 붙인다고 가정한다. 주문 DB에는 이미 상품이 있지만 OpenSearch에는 검색할 문서가 없다. Kafka에 남은 최근 변경 이벤트만 읽으면 행사 중 가격을 바꾼 상품은 들어와도, 오랫동안 바뀌지 않은 상품은 빠질 수 있다. 그래서 주문 서비스가 보관한 상품 전체를 먼저 적재하고, 그 사이 생긴 변경은 Kafka에서 이어받는다.

먼저 적재가 끝나지 않은 인덱스를 공개하지 않고, 오래된 상품 변경이 최신 버전을 덮어쓰지 못하게 한다. 검색 문서는 변경 이벤트가 적용될 때까지 주문 DB보다 늦을 수 있다. 검색에 보인 가격으로 결제를 확정하지는 않는다. 결제하기에서 주문 DB의 가격을 다시 확인한다. [주문서와 가격 확인](checkout-and-inventory.md#주문서에서-주문으로)

## 처음 검색에 연결하는 과정

인덱스는 OpenSearch가 검색에 쓰는 상품 문서의 모음이다. **별칭**은 실제 인덱스 이름이 달라져도 검색이나 색인에서 쓰는 고정 이름이다. 첫 적재 중에는 새 인덱스를 외부 검색에 연결하지 않고, 주문 서비스에서 상품을 상품 번호 순으로 나눠 읽는다. 마지막으로 읽은 번호를 다음 조회의 시작점으로 사용한다.

상품과 SKU의 원본은 주문 서비스가 관리한다. 주문을 만들 때 상품의 판매 상태와 SKU의 가격·재고를 주문 DB에서 함께 확인할 수 있도록 둔 구조다. 카탈로그 서비스의 OpenSearch는 이 원본에서 검색에 필요한 값을 가져와 색인을 만든다.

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

두 번째 페이지를 읽다 실패하면 첫 페이지만 담긴 인덱스가 남을 수 있다. 이 상태를 검색에 내보내면 고객이 판매 중인 상품을 찾지 못한다. 별칭은 적재를 마친 뒤 연결하고, 실패한 작업 인덱스는 정리한 뒤 다음 실행에서 처음부터 읽는다. 검색 별칭이 없는 동안에는 주문 서비스의 DB 검색 경로로 조회할 수 있다.

상품 101개를 한 페이지에 최대 100개씩 읽도록 준비하고 두 번째 페이지에서 오류를 냈다. 검색 별칭은 열리지 않았다. 오류를 없앤 뒤 재실행하자 첫 페이지부터 읽어 마지막 상품까지 적재했다.

기존 상품을 불러오는 도중 Kafka 소비를 그대로 진행하면, 변경을 기록할 인덱스가 준비되기 전에 처리 완료를 남길 수 있다. DB 적재만 끝내면 그사이 이미 읽은 페이지에서 바뀐 상품을 다시 발견하기 어렵다. 첫 색인은 쓰기 별칭이 생길 때까지 변경 적용을 기다리고, 적재가 실패하면 부분적으로 만든 인덱스를 버린다. 진행 위치를 따로 저장할 필요가 없는 대신, 마지막 페이지에서 실패해도 처음부터 읽어야 한다. 대량 적재를 재시작할 때 드는 시간은 측정하지 않았다.

공개 전 검사는 스캔 건수보다 인덱스 문서가 적으면 중단한다. 빈 인덱스나 중간까지만 복사한 인덱스를 검색에 연결하는 사고를 막기 위해서다. 별칭을 여는 순간에도 아직 발행하지 않았거나 적용을 기다리는 Kafka 변경이 남을 수 있다. 이미 지나간 페이지에서 바뀐 상품은 Kafka 변경을 이어서 반영한다.

## 적재 중 바뀐 가격의 반영

텀블러를 첫 페이지에서 **25,000원(v3)**으로 읽은 직후 가격이 **20,000원(v4)**으로 내렸다고 가정한다. 쓰기 별칭이 아직 없으면 Kafka에서 받은 가격 변경은 처리 완료로 표시하지 않고 다시 시도한다. 별칭이 연결되면 변경 이벤트의 새 가격을 반영한다. OpenSearch의 외부 버전 관리는 상품 원본의 버전을 비교해 늦게 들어온 v3이 v4를 덮어쓰지 못하게 한다.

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

중요한 시점은 별칭 연결과 변경 반영이다. 별칭이 열린 직후에도 텀블러 문서에 25,000원이 남아 있으면, 검색은 해당 문서를 22,000원 이하 후보에서 먼저 빼 버린다. v4가 반영된 뒤에는 같은 가격 조건으로도 텀블러를 찾을 수 있다.

시험에서는 **첫 색인을 시작하기 전에 25,000원에서 20,000원으로 바뀌는 이벤트를 Kafka에 보냈다.** 25,000원이 담긴 원본을 먼저 적재하고 별칭을 연결한 뒤, OpenSearch의 22,000원 이하 검색에서 해당 상품을 확인했다. 초기 적재 가격이 그대로 남았다면 그 조건의 검색 후보에 들지 못한다. 변경된 가격이 고객 검색에 보이기까지 걸리는 시간은 측정하지 않았다.

이 검증에서는 이벤트를 적재 전에 보내 별칭이 열리기 전에 변경이 도착하는 상황을 만들었다. 그림처럼 적재 도중 원본을 수정하는 순간까지 재현한 것은 아니다. 별도의 색인 검증에서는 먼저 버전 3을 기록하고 뒤늦게 버전 2를 보냈을 때 버전 3의 가격이 유지됐다. 전체 초기 적재의 처리량은 측정하지 않았다. [버전이 뒤바뀐 경우의 검증](../../services/catalog/boot/src/integrationTest/kotlin/com/commerce/catalog/indexing/application/ProductIndexingIT.kt)

[GitHub 실험 브랜치](https://github.com/alstn113/commerce/tree/experiment/catalog-initial-indexing) · [재현 방법](https://github.com/alstn113/commerce/blob/experiment/catalog-initial-indexing/docs/experiments/catalog-initial-indexing.md#%EC%8B%A4%ED%96%89) · [실행 결과](https://github.com/alstn113/commerce/blob/experiment/catalog-initial-indexing/docs/experiments/catalog-initial-indexing.md#%EA%B2%B0%EA%B3%BC)

첫 색인에는 기존 검색 인덱스가 없다. 초기 적재가 끝나 쓰기 별칭이 연결된 뒤에 변경을 적용한다. 위 가격 비교는 원본 서비스의 검색으로 우회한 결과인지도 확인했다. 시험에서 검색 요청은 OpenSearch가 처리했다. 이미 검색에 쓰는 인덱스를 교체하는 재색인에서는 기존 인덱스로 쓰기를 이어가면서 새 인덱스에도 같은 변경을 반영한다.

[주문 알림 보고서](notification-dispatch.md)에서는 주문 이벤트를 Kafka로 보낸 뒤 수신 기록으로 중복 발송을 막는다. 여기서는 상품 변경을 다시 받아도 검색 문서에 저장한 상품 버전을 비교하므로, 늦게 도착한 옛 가격이 최신 가격을 덮어쓰지 않는다. 두 소비자는 다루는 결과와 중복을 막는 기준이 다르다.

**확인한 값**은 적재 중 바뀐 상품의 최종 가격과 검색 경로다. 운영에서는 초기 적재 시간, 인덱싱 오류율, 가장 오래 반영되지 않은 상품 변경의 경과 시간을 본다. Kafka lag와 상품 아웃박스 대기를 함께 봐야 변경이 어느 단계에서 멈췄는지 알 수 있다.
