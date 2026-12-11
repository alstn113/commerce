# Commerce - 대규모 트래픽 이커머스 백엔드 서비스

대규모 트래픽 환경을 가정한 이커머스 백엔드 학습 프로젝트다. 사용자 계정, 상품 검색과 인기 순위, 기획전, 쿠폰 발급과 사용, 장바구니부터 결제와 취소까지의 주문 흐름, 주문 알림을 구현했다. 주문과 선착순 쿠폰 신청이 몰려도 재고와 발급 한도를 지키는지, PG 승인 응답을 잃었을 때 결제 결과를 확인하고 주문을 처리할 수 있는지 검증했다.

[핵심 구현](#핵심-구현) · [OpenAPI·AsyncAPI 명세](https://alstn113.github.io/commerce/contracts/) · [로컬 실행](#로컬-실행)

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

## 핵심 구현

- **[주문서 설계와 재고 동시성 제어](docs/reports/checkout-and-inventory.md)**
  - 장바구니에서 고른 상품 옵션(SKU)의 가격과 수량을 주문서에 저장. 결제하기에서 현재 가격과 재고를 다시 확인
  - 여러 SKU의 재고 확보와 주문 생성을 한 트랜잭션으로 처리. 주문과 부분 취소 모두 SKU ID 오름차순으로 재고 행 잠금
  - 마지막 재고 한 개에 동시 주문 10건이 몰렸을 때 1건만 성공. 별도 검증에서 한 옵션을 잠가도 다른 옵션의 주문은 완료

- **[선착순 쿠폰의 비동기 발급과 배치 처리](docs/reports/first-come-coupon-issuance.md)**
  - 발급 한도 7,300장인 행사에 **8초간 7,200건(초당 900건)** 신청을 보내는 실험을 세 방식으로 각각 세 번 반복
  - 동기 경로의 발급 완료 응답 p99는 19.3초, DB 발급 확인 p95는 18.6초. 한 회차에서 40건 미발급
  - Valkey와 Kafka로 접수와 발급을 분리해 **응답 p99 19.3초 → 57ms**. 단건 커밋이 밀리면서 DB 발급 확인 p95는 약 28초
  - 최대 50건씩 묶어 **DB 커밋 7,200회 → 185회**, **DB 발급 확인 p95 약 28초 → 0.94초(약 97% 단축)**

- **[결제 승인 응답 유실과 복구 전략](docs/reports/payment-approval-recovery.md)**
  - PG 승인 직후 서버가 멈춰도 같은 결제를 찾을 수 있도록 호출 전에 결제 시도와 결제 키를 저장
  - 승인 응답을 잃으면 PG에서 먼저 조회. 재전송 조건을 충족할 때만 같은 멱등키로 승인 요청
  - 서버 재시작 뒤에도 웹훅 없이 승인 결과 복구. 주문 종료 시 재고 반환과 쿠폰 해제 요청. 뒤늦게 확인한 승인은 취소

- **[PG 거래 대사를 통한 승인·취소 불일치 탐지](docs/reports/payment-reconciliation.md)**
  - 각 결제 시도에 대해 쇼핑몰과 PG에 남은 승인 금액과 취소 누계를 각각 대조
  - 2만원 결제에서 PG에만 반영된 1만원 부분 취소를 발견. 어느 품목이 취소됐는지는 금액만으로 알 수 없어 주문 상태를 유지하고 차이를 기록

- **[주문·결제의 분산 트랜잭션과 보상 처리](docs/reports/order-payment-and-compensation.md)**
  - 주문 서비스가 재고 확보 → 쿠폰 예약 → PG 승인 → 쿠폰 사용 확정 순으로 조율(Saga)
  - 카드 승인 거절 시 쿠폰 예약을 해제하고 다른 카드로 결제할 수 있도록 재고는 재결제 기한까지 유지
  - 승인 뒤 쿠폰 확정이 거절되는 상황을 재현. PG 취소 응답을 잃어도 재처리 뒤 결제 취소, 재고 반환, 쿠폰 해제가 각각 한 번씩 반영되는 것을 확인

- **[주문 알림의 비동기 처리와 분산 발송 제어](docs/reports/notification-dispatch.md)**
  - 외부 알림 업체 호출을 결제 응답에서 분리. Transactional Outbox로 결제와 이벤트를 함께 커밋하고 Kafka 발행 실패 시 재시도
  - Kafka 컨슈머가 이벤트 ID로 중복을 걸러 같은 이벤트가 다시 와도 발송 작업은 한 건만 생성
  - 발송 워커는 DB에 등록된 작업을 SKIP LOCKED와 작업 임대(lease)로 분담
  - 여러 발송 워커가 Valkey에서 공용 한도를 공유해 업체 발송 요청을 합계 초당 200건으로 제한

- **[OpenSearch 초기 색인과 변경 이벤트 동기화](docs/reports/opensearch-initial-indexing.md)**
  - Kafka에 변경 기록이 없는 상품도 검색되도록 기존 상품을 모두 적재한 뒤 검색 별칭을 연결. 중간에 실패한 인덱스는 공개하지 않는 것을 확인
  - Kafka에 쌓인 변경을 이어서 반영. 늦게 도착한 낮은 버전이 최신 상품 문서를 덮어쓰지 않는 것을 별도로 확인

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
