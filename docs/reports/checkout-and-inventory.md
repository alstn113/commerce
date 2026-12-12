# 주문서 설계와 재고 동시성 제어

## 목차

- [상품, SKU와 주문서의 데이터 모델](#상품-sku와-주문서의-데이터-모델)
  - [장바구니의 역할](#장바구니의-역할)
  - [주문서에 남기는 구매 조건](#주문서에-남기는-구매-조건)
- [주문서에서 주문으로](#주문서에서-주문으로)
  - [같은 SKU에 주문이 겹친 경우](#같은-sku에-주문이-겹친-경우)
  - [여러 SKU를 잠그는 순서](#여러-sku를-잠그는-순서)

고객이 기본 티셔츠의 빨강 M 두 장과 파랑 M 한 장을 장바구니에 담는다. 지금 결제할 것은 빨강 M 두 장뿐이다. 구매하기를 누르면 주문서에 빨강 M의 가격과 수량을 따로 저장한다. 다른 탭에서 장바구니를 바꿔도 고객이 확인한 구매 조건을 보관하기 위해서다. 주문은 고객이 **결제하기**를 누른 뒤에 생성한다.

주문서를 읽는 사이 빨강 M이 한 장만 남으면 파랑 M이 아무리 많아도 빨강 M 두 장을 내줄 수 없다. 고객이 응답을 기다리다 결제하기를 다시 누르는 경우도 있다. 주문 서비스는 같은 주문서로 주문을 한 건만 만든다. 여러 옵션을 함께 주문하면 모든 옵션의 재고를 확보해야 주문을 남긴다. 두 조건은 주문 DB의 한 트랜잭션에서 지킨다. 쿠폰 예약과 PG 승인은 커밋 뒤에 처리한다.

## 상품, SKU와 주문서의 데이터 모델

상품은 ‘기본 티셔츠’처럼 고객이 찾아보는 판매 단위다. **SKU**는 ‘빨강 M’처럼 실제로 판매하고 재고를 세는 옵션 조합이다. 빨강 M이 품절돼도 파랑 M은 판매할 수 있고, 두 옵션의 가격도 따로 바꿀 수 있다.

```mermaid
erDiagram
    carts ||--o{ cart_items : "담은 품목"
    products ||..o{ skus : "판매 옵션"
    checkouts ||..|{ checkout_items : "고른 품목"
    skus ||..o{ cart_items : "구매 후보"
    skus ||..o{ checkout_items : "구매 조건 저장"
    checkouts ||..o| orders : "주문서당 주문 최대 한 건"

    products["상품"] {
        bigint id PK "상품 번호"
        string name "상품명"
    }
    skus["SKU"] {
        bigint id PK "SKU 번호"
        bigint product_id "상품 번호"
        string first_option_value "색상"
        string second_option_value "사이즈"
        bigint price_amount "현재 단가"
        bigint available_quantity "판매 가능 수량"
    }
    carts["장바구니"] {
        bigint user_id PK "고객 번호"
    }
    cart_items["장바구니 품목"] {
        bigint user_id PK "고객 번호"
        bigint sku_id PK "SKU 번호"
        int quantity "담은 수량"
    }
    checkouts["주문서"] {
        bigint id PK "주문서 번호"
        bigint total_amount "상품 금액"
        bigint discount_amount "할인액"
        datetime expires_at "만료 시각"
    }
    checkout_items["주문서 품목"] {
        bigint checkout_id "주문서 번호"
        bigint sku_id "SKU 번호"
        string product_name "당시 상품명"
        string option_summary "당시 옵션"
        bigint unit_price "당시 단가"
        int quantity "확인한 수량"
    }
    orders["주문"] {
        bigint id PK "주문 번호"
        bigint checkout_id UK "한 주문서에 주문 한 건"
    }
```

장바구니 품목은 고객 번호와 SKU로, 주문서 품목은 주문서 번호와 SKU로 구분한다. 주문의 `checkout_id`에는 유일 제약이 있어 같은 주문서로 주문이 두 건 생기지 않는다.

장바구니·주문서·주문·재고는 같은 주문 DB에 있다. 고객이 장바구니나 주문서를 열면 주문 서비스가 상품과 SKU를 조회한다. 할인 조회와 사용 예약은 쿠폰 서비스가 맡는다. 주문서에서 쿠폰을 고르면 결제 예정 금액만 바뀐다. 실제 예약은 재고를 확보한 뒤 [결제 준비 단계](order-payment-and-compensation.md)에서 한다.

### 장바구니의 역할

장바구니는 나중에 살 물건까지 담아 두고 수량을 바꿀 수 있는 공간이다. 고객과 SKU별로 한 줄에 수량을 저장하고, 같은 옵션을 다시 담으면 그 줄의 수량을 늘린다. 가격은 장바구니를 볼 때 현재 판매가를 읽어 표시한다. 장바구니에 담아 둔 동안에도 다른 고객이 같은 재고를 살 수 있다.

### 주문서에 남기는 구매 조건

빨강 M 두 장만 고르고 구매하기를 누르면 주문서에 그 SKU와 수량, 당시 상품명·옵션·단가가 들어간다. 한 장이 10,000원이면 상품 금액은 20,000원이다. 파랑 M 한 장은 장바구니에 그대로 있고 이번 주문서에는 들어가지 않는다. 다른 탭에서 장바구니의 빨강 M을 세 장으로 바꿔도 주문서에는 두 장이 남는다.

장바구니의 현재 값으로 곧바로 주문을 만들면 고객이 확인한 수량이나 금액과 실제 주문이 달라질 수 있다. 주문 서비스는 주문서에 저장한 수량으로 주문하되 단가는 현재 판매가와 대조한다. 판매자가 단가를 바꿨다면 기존 주문서로 결제할 때 변경을 알리고 고객이 새 가격을 담은 주문서를 다시 확인하게 한다.

주문서의 `expires_at`은 저장한 구매 조건으로 주문을 만들 수 있는 기한이다. 기본값은 주문서를 만든 시점부터 30분이다. 이 기간에 재고까지 확보해 두면 결제하지 않는 고객도 재고를 오래 점유할 수 있다.

## 주문서에서 주문으로

재고 확보를 PG 승인 뒤까지 미루면 돈을 받은 뒤에야 품절을 알게 될 수 있다. 주문 서비스는 고객이 **결제하기**를 누르면 판매 조건을 다시 확인하고 주문을 만들면서 재고를 확보한다. 새 결제를 시작할 수 있는 기한과 주문 이행 기한은 모두 재고를 확보한 시점부터 센다.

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
    rect.actor[name="CP"] { fill: #dcfce7 !important; stroke: #16a34a !important; stroke-width: 1.5px; }
    rect.actor[name="DB"] { fill: #dbeafe !important; stroke: #3b82f6 !important; stroke-width: 1.5px; }
    rect.activation0, rect.activation1, rect.activation2 { fill: #fbcfe8 !important; stroke: #a23a67 !important; }
---
sequenceDiagram
    participant C as 고객
    participant O as 주문 API
    participant DB as 주문 DB<br/>(MySQL)
    participant CP as 쿠폰 서비스
    C->>O: 빨강 M 두 장으로 주문서 열기
    O->>DB: 당시 상품명과 단가·수량 저장
    O-->>C: 주문서와 결제 예정 금액
    C->>O: 같은 주문서로 결제하기
    activate O
    O->>DB: 주문서·SKU 잠금 뒤 금액·판매·재고 확인
    alt 판매 조건이 맞음
        O->>DB: 주문 생성·재고 확보·주문서 완료 기록
        DB-->>O: 커밋
    else 단가 변경 또는 품절
        DB-->>O: 변경 없이 트랜잭션 종료
    end
    deactivate O
    break 주문을 만들지 못한 경우
        O-->>C: 단가 변경 또는 품절 안내
    end
    opt 주문서에서 쿠폰을 선택한 경우
        O->>CP: 쿠폰 사용 예약
    end
    O-->>C: 결제 준비 결과
```

분홍색 막대는 주문 API가 주문서와 SKU를 다시 확인하고 주문을 만드는 트랜잭션이다. 주문 서비스는 주문서 행을 먼저 잠근다. 같은 주문서로 결제하기를 다시 요청하면 이미 만든 주문을 사용한다. 동시에 결제하기를 두 번 누른 시험에서도 주문 한 건만 남고 재고는 한 번만 줄었다.

처음 주문을 만들 때는 SKU 행에 비관적 잠금을 걸고 판매 상태와 단가, 재고를 다시 확인한다. 잠금 없이 읽은 값으로 주문을 저장하면 그사이에 다른 주문이 마지막 재고를 가져갈 수 있다. 주문 저장이 실패하면 같은 트랜잭션의 재고 변경도 롤백된다.

주문 생성과 재고 확보를 함께 커밋한 뒤 쿠폰을 예약한다. 예약에 실패해도 이미 만든 주문으로 결제 준비를 다시 할 수 있다. 새 결제를 시작할 수 있는 기본 기한은 재고 확보 후 15분이고 주문 이행 기한은 30분이다. 주문이 만료되면 재고를 반환하고 쿠폰은 해제 명령이 처리되면 다시 쓸 수 있다. [결제와 주문 보상](order-payment-and-compensation.md)

**주문서의 가격 검증.** 주문서를 열어 둔 상태에서 단가를 10,000원에서 12,000원으로 바꿨다. 기존 주문서로 결제하기를 눌렀을 때 주문이 생기지 않았고 재고도 그대로였다. 새 주문서에는 12,000원이 들어갔다.

주문이 SKU 잠금을 기다리는 동안 판매자가 단가 변경을 커밋한 경우도 확인했다. 주문 서비스는 잠금을 얻은 뒤 바뀐 단가를 읽고 주문을 만들지 않았다. 재고도 그대로였다.

### 같은 SKU에 주문이 겹친 경우

**마지막 재고 한 장에 서로 다른 고객 10명이 동시에 주문했을 때 한 건만 성공했다.** 주문 10건이 같은 시점에 시작하도록 맞춘 통합 검증이다. 아홉 건은 품절로 끝났고 재고는 0장이 됐다.

**잠금의 영향 범위.** 주문 DB에서 빨강 M의 SKU 행을 잠근 채 주문 두 건을 넣었다. 빨강 M 주문은 기다렸고, 같은 상품의 파랑 M 주문은 잠금이 풀리기 전에 끝났다.

상품 전체를 잠그면 재고를 따로 관리하는 다른 옵션의 주문까지 기다려야 한다. SKU별로 잠그면 이런 대기는 줄지만 인기 옵션 하나에 주문이 몰릴 때는 여전히 해당 행의 잠금을 기다려야 한다.

### 여러 SKU를 잠그는 순서

새 주문과 부분 취소가 모두 빨강 M과 파랑 M의 재고를 바꾼다고 가정한다. 새 주문은 빨강 M부터, 부분 취소는 파랑 M부터 잠그면 각자 다음 행을 잠그려 할 때 서로 기다리는 교착이 생길 수 있다. 주문 서비스는 여러 SKU를 함께 주문할 때 SKU ID가 작은 행부터 잠근다. 부분 취소로 재고를 돌려줄 때도 같은 순서로 갱신해 교착 가능성을 줄인다.

주문한 옵션 중 하나라도 품절이면 재고 확보와 주문 생성이 모두 롤백된다. 통합 테스트에서 재고가 5개인 상품과 품절 상품을 하나씩 함께 주문했다. 주문은 품절로 거절됐고 첫 상품의 재고는 5개 그대로였다.

새 주문과 부분 취소를 겹친 시험은 교착 오류 없이 끝났다. 잠금 순서를 없앤 조건은 시험하지 않았다.

[GitHub 실험 브랜치](https://github.com/alstn113/commerce/tree/experiment/order-sku-lock) · [재현 방법](https://github.com/alstn113/commerce/blob/experiment/order-sku-lock/docs/experiments/order-sku-lock.md#%EC%8B%A4%ED%96%89) · [실행 결과](https://github.com/alstn113/commerce/blob/experiment/order-sku-lock/docs/experiments/order-sku-lock.md#%EA%B2%B0%EA%B3%BC)

**확인한 값**은 성공·품절 건수, 남은 재고, 서로 다른 SKU의 주문이 끝난 순서다. 인기 옵션 하나에 주문이 몰릴 때의 초당 처리량과 장시간 부하에서의 주문 처리량은 측정하지 않았다. 부하 시험을 한다면 같은 SKU와 여러 SKU 조건을 나누고, 잠금 대기 p95, 교착 재시도 수, DB 커넥션 획득 시간을 함께 확인한다.
