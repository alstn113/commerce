# Commerce - 대규모 트래픽 이커머스 백엔드 서비스

대규모 트래픽 환경을 가정한 이커머스 백엔드 학습 프로젝트다. 사용자 계정, 상품 검색과 인기 순위, 기획전, 쿠폰 발급과 사용, 장바구니부터 결제와 취소까지의 주문 흐름, 주문 알림을 구현했다. 주문과 선착순 쿠폰 신청이 몰려도 재고와 발급 한도를 지키는지, PG 승인 응답을 잃었을 때 결제 결과를 확인하고 주문을 처리할 수 있는지 검증했다.

[주요 설계와 검증](#주요-설계와-검증) · [OpenAPI·AsyncAPI 명세](https://alstn113.github.io/commerce/contracts/) · [로컬 실행](#로컬-실행)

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
  - 장바구니에서 고른 옵션(SKU)의 단가와 수량을 주문서에 저장하고 결제하기를 누르면 현재 가격과 재고를 다시 확인
  - **여러 SKU의 재고 확보와 주문 생성을 한 트랜잭션으로 처리하며** 주문과 부분 취소 모두 SKU ID 순서로 재고 행을 잠금
  - 마지막 재고 1개를 동시에 주문한 10건 중 1건만 성공
  - 두 품목을 함께 주문했을 때 하나가 품절이면 다른 품목의 재고도 그대로 유지

- **[선착순 쿠폰의 비동기 발급과 배치 처리](docs/reports/first-come-coupon-issuance.md)**
  - 7,300장 한정 선착순 쿠폰에 **8초간 7,200건(초당 900건)** 신청
  - 동기 발급은 같은 발급 카운터를 한 건씩 갱신하며 성공 응답 p99는 19.3초였고 일부 요청은 타임아웃으로 실패
  - Valkey에서 수량을 확보하고 Kafka에 요청을 저장한 시점에 접수를 알리도록 바꿔 접수 응답 p99는 57ms
  - 한 건씩 커밋하던 Kafka 컨슈머에 발급 대기가 쌓여 같은 쿠폰의 신청을 최대 50건씩 한 트랜잭션에 저장
  - **DB 커밋 7,200회 → 185회**, **신청부터 DB 발급 확인까지 p95 약 28초 → 0.94초(약 97% 단축)**

- **[결제 승인 응답 유실과 복구 전략](docs/reports/payment-approval-recovery.md)**
  - 승인 응답을 잃어도 같은 거래를 조회할 수 있도록 PG 호출 전에 결제 시도와 결제 키를 저장
  - PG 조회 결과와 주문 상태·기한을 확인해 같은 멱등키로 승인을 다시 요청할지 결정
  - PG 승인 직후 응답이 끊기고 주문 서버가 재시작된 경우에도 **웹훅 없이 결제와 쿠폰 사용을 확정**
  - 주문 이행 기한이 지나면 재고를 반환하고 쿠폰 해제를 요청하며 뒤늦게 확인한 승인은 남은 금액만큼 취소

- **[PG 거래 대사를 통한 승인·취소 불일치 탐지](docs/reports/payment-reconciliation.md)**
  - 승인이 끝난 거래까지 포함해 결제 시도별로 주문 DB와 PG의 **승인 금액과 취소 누계를 대조**
  - PG에만 반영된 부분 취소는 금액만으로 품목을 특정할 수 없어 차이를 기록하고 주문 상태를 유지

- **[주문·결제의 분산 트랜잭션과 보상 처리](docs/reports/order-payment-and-compensation.md)**
  - 재고 확보와 쿠폰 예약을 마치면 PG에 승인을 요청하고 승인 후 쿠폰 사용 확정 요청을 아웃박스에 기록
  - 카드 승인이 거절되면 쿠폰 해제를 요청하고 다른 카드로 다시 결제할 수 있도록 기한까지 재고를 유지
  - 승인 후 쿠폰 확정이 거절되면 PG 취소를 확인한 뒤 재고를 반환하고 쿠폰 예약 해제를 요청
  - PG 취소 응답을 잃고 재처리해도 **결제 취소, 재고 반환, 쿠폰 해제는 각각 한 번만 반영**

- **[주문 알림의 비동기 처리와 분산 발송 제어](docs/reports/notification-dispatch.md)**
  - 알림 업체의 응답을 기다리지 않고 결제를 마칠 수 있도록 발송을 비동기로 분리
  - 트랜잭셔널 아웃박스로 결제 상태와 이벤트를 함께 커밋해 Kafka 발행에 실패하면 릴레이가 재시도
  - 컨슈머가 이벤트 ID로 중복을 걸러 같은 이벤트를 세 번 받아도 발송 작업은 한 건만 등록
  - 워커는 SKIP LOCKED와 작업 임대로 발송을 분담하고 Valkey에서 **전체 발송 요청을 초당 200건으로 제한**

- **[OpenSearch 초기 색인과 변경 이벤트 동기화](docs/reports/opensearch-initial-indexing.md)**
  - Kafka에 변경 기록이 없는 상품도 검색할 수 있도록 **기존 상품을 모두 적재한 뒤 검색 별칭을 연결**
  - 두 번째 페이지를 읽다가 실패하면 첫 페이지만 담긴 인덱스는 공개하지 않음
  - 첫 색인 전에 도착한 가격 변경은 쓰기 별칭이 생긴 뒤 재처리해 검색 결과에 반영
  - 이전 버전의 가격 변경 이벤트가 늦게 도착해도 검색 결과는 최신 가격을 유지

## 기술 스택

| 구분 | 기술 |
| --- | --- |
| 서버 | Kotlin, Java 25, Spring Boot 4, Spring Data JPA, Spring Cloud Gateway |
| 테스트 | Kotest, MockK, REST Assured, Testcontainers, k6 |
| 인프라 | MySQL 8.4, Valkey 9, Kafka 4.1, OpenSearch 3.9 |

## 로컬 실행

Docker를 켜고 저장소 루트에서 데모를 시작한다.

```sh
python3 scripts/demo.py start
```

데모가 준비되면 [쇼핑몰 둘러보기](http://localhost:8000/demo/)에서 주문, 결제, 취소를 해볼 수 있다.

[로컬 실행 및 테스트 방법](docs/local-development.md)
