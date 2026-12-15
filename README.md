# Commerce - 대규모 트래픽 이커머스 백엔드 서비스

대규모 트래픽 환경을 가정한 이커머스 백엔드 학습 프로젝트다. 사용자 계정, 상품 검색과 인기 순위, 기획전, 쿠폰 발급과 사용, 장바구니부터 결제와 취소까지의 주문 흐름, 주문 알림을 구현했다. 주문과 선착순 쿠폰 신청이 몰려도 재고와 발급 한도를 지키는지, PG 승인 응답을 잃었을 때 결제 결과를 확인하고 주문을 처리할 수 있는지 검증했다.

[주요 설계와 검증](#주요-설계와-검증) · [OpenAPI·AsyncAPI 명세](https://alstn113.github.io/commerce/contracts/) · [로컬 실행](#로컬-실행)

## 기술 스택

| 구분 | 기술 |
| --- | --- |
| 서버 | Kotlin, Java 25, Spring Boot 4, Spring Data JPA, Spring Cloud Gateway |
| 테스트 | Kotest, MockK, REST Assured, Testcontainers, k6 |
| 인프라 | MySQL 8.4, Valkey 9, Kafka 4.1, OpenSearch 3.9 |

## 아키텍처

```mermaid
---
config:
  flowchart:
    nodeSpacing: 18
    rankSpacing: 48
---
flowchart TB
    accTitle: 커머스의 서비스와 외부 연동
    accDescr: HTTP 클라이언트는 gateway로 요청을 보낸다. order-service와 coupon-service는 Kafka로 메시지를 보내고 받으며, notification-service와 catalog-service는 Kafka 이벤트를 받는다. order-service는 PG사를, notification-service는 외부 알림 서비스를 호출한다. Commerce 내부에 MySQL, Valkey, OpenSearch가 있다.
    subgraph commerce["Commerce"]
        gw["gateway<br/>요청 전달과 제한"]
        users["user-service<br/>사용자"]
        catalog["catalog-service<br/>검색과 인기 순위"]
        orders["order-service<br/>상품과 장바구니<br/>주문과 결제"]
        notifications["notification-service<br/>알림 처리"]
        coupons["coupon-service<br/>선착순 쿠폰"]
        display["display-service<br/>기획전"]
        kafka@{ shape: h-cyl, label: "Kafka" }
        mysql[("MySQL")]
        valkey[("Valkey")]
        search[("OpenSearch")]
    end

    client["HTTP 클라이언트"] --> gw
    gw --> catalog
    gw --> orders
    gw --> notifications
    gw --> coupons
    gw --> users
    gw --> display
    catalog <-..-> kafka
    orders <-..-> kafka
    coupons <-..-> kafka
    notifications <-..-> kafka
    orders --> pg["PG사"]
    notifications --> provider["외부 알림 서비스"]

    %% 저장소를 오른쪽 아래 같은 행에 배치한다.
    display ~~~ mysql & valkey & search
    style commerce fill:none,stroke:#94a3b8

    %% 여섯 서비스의 배치를 유지하며 Kafka에서 catalog와 notification으로만 화살표를 표시한다.
    linkStyle 7,10 marker-end:none
    classDef customer fill:#ffedd5,color:#7c2d12,stroke:#ea580c,stroke-width:1.5px
    classDef service fill:#dcfce7,color:#14532d,stroke:#16a34a,stroke-width:1.5px
    classDef infra fill:#dbeafe,color:#1e3a8a,stroke:#3b82f6,stroke-width:1.5px
    classDef external fill:#f3e8ff,color:#581c87,stroke:#9333ea,stroke-width:1.5px,stroke-dasharray:4 2
    class client customer
    class gw,catalog,orders,users,display,coupons,notifications service
    class kafka,mysql,valkey,search infra
    class pg,provider external
```

[서비스 간 호출과 이벤트](docs/architecture/02-containers.md) · [서비스별 저장소](docs/architecture/local-infrastructure.md) · [서비스별 데이터 모델과 ERD](docs/architecture/04-data.md)

## 주요 설계와 검증

- **[주문서 설계와 재고 동시성 제어](docs/reports/checkout-and-inventory.md)**
  - 장바구니에서 구매 시 고객이 확인한 옵션(SKU)의 가격과 수량을 주문서에 고정하고, 그사이 가격이 바뀌면 주문을 거절
  - 재고는 주문서가 아니라 결제하기 시점에 확보해 결제하지 않는 고객이 재고를 묶어 두지 않고 결제 뒤 품절도 생기지 않음
  - 여러 상품을 한 번에 주문해도 **SKU 행을 ID 순서로 잠가 교착 없이** 재고를 차감

- **[선착순 쿠폰의 비동기 발급과 배치 처리](docs/reports/first-come-coupon-issuance.md)**
  - 선착순 쿠폰 7,300장을 **초당 900건씩 8초간 7,200건** 신청하는 상황
  - 동기 발급은 같은 발급 카운터를 한 건씩 갱신하며 성공 응답 p99는 19.3초였고 일부 요청은 타임아웃으로 실패
  - Valkey에서 수량을 확보하고 Kafka에 요청을 저장한 시점에 접수를 알리도록 바꿔 **접수 응답 p99를 0.1초 미만**으로 줄임
  - 한 건씩 커밋하던 Kafka 컨슈머에 발급 대기가 쌓여 **DB 발급 확인까지 p95가 28초**로 늘어남
  - 같은 쿠폰의 신청을 최대 50건씩 배치로 처리해 **DB 커밋 7,200회 → 185회**, **p95 0.94초(약 97% 단축)**

- **[결제 승인 응답 유실과 복구 전략](docs/reports/payment-approval-recovery.md)**
  - 승인 응답을 잃어도 같은 거래를 조회할 수 있도록 PG 호출 전에 결제 시도와 결제 키를 저장
  - 승인 응답이 끊긴 결제는 PG에서 승인 여부를 조회해 **다시 결제하지 않고 주문을 완료**
  - PG에 요청이 닿지 않았으면 같은 멱등키로 승인을 다시 요청
  - 주문 이행 기한이 지나면 재고를 반환하고 쿠폰 해제를 요청하며, 그 뒤에 확인된 승인은 자동으로 취소

- **[PG 거래대사를 통한 결제 불일치 탐지](docs/reports/payment-reconciliation.md)**
  - 매일 아침 전날 결제를 비교해 주문 DB의 **결제 원장과 PG 정산 내역**이 어긋난 결제를 찾음
  - PG 관리자 화면에서만 취소된 결제는 주문을 그대로 두고 불일치로 기록
  - PG에는 승인됐지만 결제 원장에 없는 결제도 불일치로 기록해 승인 복구가 놓친 건을 찾음

- **[주문·결제의 분산 트랜잭션과 보상 처리](docs/reports/order-payment-and-compensation.md)**
  - 재고 확보 → 쿠폰 예약 → PG 승인 순으로 되돌리기 쉬운 것부터 진행해 앞 단계가 실패하면 결제 전에 멈춤
  - 결과가 바로 필요한 쿠폰 예약과 PG 승인은 HTTP로, 쿠폰 해제와 사용 확정은 Kafka로 보냄
  - 카드 승인이 거절되면 쿠폰 해제를 요청하고 다른 카드로 다시 결제할 수 있도록 기한까지 재고를 유지
  - 승인 결과와 쿠폰 사용 확정 요청을 한 트랜잭션으로 아웃박스에 기록해 **쿠폰 서비스가 멈춰도 확정 요청을 잃지 않음**

- **[주문 알림의 비동기 처리와 분산 발송 제어](docs/reports/notification-dispatch.md)**
  - 주문이 알림 업체의 응답을 기다리지 않도록 발송을 비동기로 분리
  - 트랜잭셔널 아웃박스로 결제 상태와 이벤트를 함께 커밋해 Kafka 발행에 실패하면 릴레이가 재시도
  - 컨슈머가 이벤트 ID로 중복을 걸러 같은 이벤트를 여러 번 받아도 발송 작업은 한 건만 등록
  - 워커는 SKIP LOCKED로 발송을 분담하고 작업 임대로 업체 응답을 기다리는 동안 **다른 워커의 중복 발송을 막음**
  - 업체 발송 한도를 넘지 않도록 모든 워커가 Valkey 슬라이딩 윈도우를 공유해 **전체 발송을 초당 200건으로 제한**

- **[OpenSearch 초기 색인과 변경 이벤트 동기화](docs/reports/opensearch-initial-indexing.md)**
  - 빈 검색 인덱스는 Kafka에 최근 변경만 남아 주문 서비스에서 **상품 전체를 먼저 색인한 뒤 변경 이벤트로 이어 받음**
  - 읽은 상품이 모두 색인된 뒤에만 검색에 연결해 일부 상품만 검색되는 일을 막음
  - 적재가 끝날 때까지 변경 이벤트 처리를 미루고, 상품 버전을 비교해 적재한 값보다 옛 변경은 버림

## 로컬 실행

Docker를 켜고 저장소 루트에서 데모를 시작한다.

```sh
python3 scripts/demo.py start
```

데모가 준비되면 [쇼핑몰 둘러보기](http://localhost:8000/demo/)에서 주문, 결제, 취소를 해볼 수 있다.

[로컬 실행 및 테스트 방법](docs/local-development.md)
