# OpenSearch 초기 색인과 변경 이벤트 동기화

## 목차

- [문제](#문제)
- [전체 적재 뒤 변경 이벤트로 이어 받기](#전체-적재-뒤-변경-이벤트로-이어-받기)
- [적재와 변경 반영의 흐름](#적재와-변경-반영의-흐름)
- [변경을 미루고 버전으로 가리는 이유](#변경을-미루고-버전으로-가리는-이유)
- [장애가 났을 때](#장애가-났을-때)
- [관련 자료](#관련-자료)

## 문제

기존 쇼핑몰에 OpenSearch 검색을 처음 붙인다고 가정한다. 주문 DB에는 이미 상품이 있지만 OpenSearch에는 검색할 문서가 없다. Kafka의 상품 변경 이벤트만 읽으면 오래 바뀌지 않은 상품이 빠진다. 보존 기간이 지나 지워진 이벤트는 오프셋을 되감아도 읽을 수 없기 때문이다. 반대로 주문 DB를 한 번만 훑으면 적재하는 동안 이미 읽은 상품의 가격이 바뀌어도 알 수 없다.

## 전체 적재 뒤 변경 이벤트로 이어 받기

상품과 SKU의 원본은 주문 서비스의 DB이고, Kafka product-events에는 최근 변경만 남는다. 그래서 검색 서비스는 주문 서비스에서 상품 전체를 먼저 읽어 색인한 뒤 변경 이벤트로 이어 받는다.

| 문제 | 해결 |
|---|---|
| 오래 바뀌지 않은 상품은 Kafka에 없다 | 주문 서비스의 내부 조회 API에서 상품 전체를 나눠 읽어 첫 작업 인덱스(products-v1)에 색인한다 |
| 일부만 적재한 인덱스를 공개하면 나머지 상품을 찾을 수 없다 | 마지막 페이지까지 읽고 인덱스 문서 수가 읽은 상품 수 이상인지 확인한 **뒤에만** 별칭을 연결한다 |
| 적재 중 바뀐 변경을 놓치면 옛 값이 남는다 | 별칭이 없는 동안 색인 컨슈머는 오프셋을 커밋하지 않고 **변경 반영을 미룬다** |
| 적재한 값보다 옛 변경이 나중에 반영될 수 있다 | 상품 버전을 OpenSearch 외부 버전으로 써서 **낮은 버전은 버린다** |

별칭은 실제 인덱스 이름이 바뀌어도 검색과 색인에 계속 쓰는 고정 이름이다. 검색 서비스는 쓰기에 products, 검색에 products-visible을 쓰고, 첫 적재 인덱스는 이 두 별칭 없이 만들어 적재 검사를 마친 뒤에 연결한다.

```mermaid
flowchart LR
    %% 보고서에서 역할 색을 지정함
    subgraph ORDER["order-service"]
        ODB[("order-db<br/>상품·SKU")] -->|"같은 트랜잭션에 기록"| OUTBOX["product_outbox_events<br/>아웃박스 릴레이"]
    end

    subgraph CATALOG["catalog-service"]
        BOOT["초기 적재 작업"]
        IDX["색인 컨슈머"]
    end

    subgraph SEARCH["OpenSearch"]
        INDEX[("products-v1<br/>첫 작업 인덱스")]
        ALIAS["별칭<br/>products(쓰기)<br/>products-visible(검색)"]
        ALIAS --> INDEX
    end

    ODB -->|"scan API로 페이지 단위 조회"| BOOT
    OUTBOX -->|"변경 발행"| K["Kafka<br/>product-events"]
    K -->|"소비"| IDX
    BOOT -->|"스냅샷 색인"| INDEX
    BOOT -->|"적재 검사 뒤 연결"| ALIAS
    IDX -->|"별칭이 열린 뒤 변경 반영"| ALIAS

    style ORDER fill:#94a3b818,stroke:#94a3b8
    style CATALOG fill:#94a3b818,stroke:#94a3b8
    style SEARCH fill:#94a3b818,stroke:#94a3b8
    classDef service fill:#dcfce7,color:#14532d,stroke:#16a34a,stroke-width:1.5px
    classDef infra fill:#dbeafe,color:#1e3a8a,stroke:#3b82f6,stroke-width:1.5px
    class OUTBOX,BOOT,IDX service
    class ODB,K,INDEX,ALIAS infra
```

## 적재와 변경 반영의 흐름

첫 페이지에서 텀블러 가격을 **25,000원**(v3)으로 읽은 직후 **20,000원**(v4)으로 내렸다고 가정한다.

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
    participant O as order-service
    participant B as catalog-service<br/>초기 적재 작업
    participant W as catalog-service<br/>색인 컨슈머
    participant K as Kafka<br/>product-events
    participant S as OpenSearch
    B->>O: 첫 페이지 조회
    O-->>B: 텀블러 25,000원 v3
    B->>S: 작업 인덱스에 v3 저장
    O->>K: 가격 변경 20,000원 v4 발행
    K->>W: 상품 변경 전달
    Note over W,S: 쓰기 별칭 전에는 변경 반영을 재시도
    B->>S: 나머지 상품 적재, 문서 수 확인 후 별칭 연결
    W->>S: 텀블러 v4 반영
```

1. 초기 적재 작업이 상품을 상품 번호 순으로 페이지(기본 1,000개)씩 읽는다. 삭제·판매중지 상품도 문서로 적재하고 products-visible만 ON_SALE 상품을 보인다.
2. 상품이 바뀌면 주문 서비스가 같은 트랜잭션에서 상품 아웃박스 테이블에 기록하고, 릴레이가 product-events로 발행한다. 이벤트에 이름·카테고리·가격·상태와 버전이 모두 실려 있어 검색 서비스는 주문 서비스를 다시 읽지 않고 그대로 색인한다. 버전은 값이 실제로 바뀐 변경마다 1씩 오른다.
3. 별칭이 없는 동안 색인 컨슈머는 오프셋을 커밋하지 않고 0.5초에서 최대 30초 간격으로 다시 시도한다. 색인은 멈추고 Kafka lag만 쌓인다.
4. 마지막 페이지까지 읽고 새 인덱스의 문서 수가 읽은 상품 수 이상이면 별칭을 연결한다.
5. 별칭이 열리면 컨슈머가 밀린 변경을 반영한다. 처음 뜨는 컨슈머 그룹은 보존된 이벤트를 가장 오래된 것부터 읽지만, 외부 버전은 문서보다 높은 버전만 받으므로 v3 이하는 덮어쓰지 못한다.

## 변경을 미루고 버전으로 가리는 이유

별칭이 없다는 이유로 컨슈머가 v4 이벤트를 처리한 것으로 기록하면 v4는 영영 반영되지 않고 첫 페이지의 옛 가격이 남는다. 그러면 22,000원 이하 상품을 찾는 검색이 텀블러를 후보에서 제외한다. 주문 DB 재확인은 후보를 걸러 낼 뿐 빠진 후보를 되살리지 못한다. 그래서 별칭이 열릴 때까지 이벤트를 처리하지 않고 미룬다.

페이지마다 별도 요청이라 적재는 한 시점의 스냅샷이 아니다. 그래서 읽은 뒤 바뀐 상품과 오래된 이벤트가 섞여 들어오고, 이를 버전 비교로 가린다. 같은 이벤트를 두 번 색인하면 두 번째는 반영되지 않는다. 가격을 두 번 바꾼 경우에는 두 이벤트가 모두 유효하므로, 중복 제거가 아니라 버전 비교로 마지막 값만 남긴다.

## 장애가 났을 때

- **적재 중 조회가 실패하거나 색인이 상품을 거절한 경우:** 별칭을 연결하지 않고 작업 인덱스를 지운 뒤 30초 뒤 다음 실행에서 처음부터 다시 읽는다. 진행 위치는 저장하지 않는다.
- **프로세스가 죽어 작업 인덱스를 지우지 못한 경우:** 작업 임대와 인덱스가 1시간 뒤 낡은 것으로 풀리고 다음 실행이 다시 시작한다.
- **별칭이 아직 없는 동안 검색이 들어온 경우:** 검색은 주문 서비스의 DB 검색으로 넘어간다. 검색어가 2자 미만이면 결과 없이 안내만 준다.
- **연결 직후 검색에 낡은 가격이 보이는 경우:** 결제하기가 잠근 SKU 가격이 주문서의 단가와 다르면 주문을 거절하므로 낡은 가격으로 결제되지는 않는다.

## 관련 자료

- [주문서 설계와 재고 동시성 제어](checkout-and-inventory.md)
