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
  - 장바구니에서 이번에 살 상품 옵션(SKU)의 가격과 수량을 주문서에 저장. 결제하기에서 가격과 재고를 다시 확인
  - 여러 옵션 중 하나라도 품절이면 주문 전체를 중단하도록 모든 SKU의 재고 확보와 주문 생성을 한 트랜잭션으로 처리. 주문과 부분 취소는 SKU ID 오름차순으로 잠가 교착 위험 감소
  - 재고 하나에 주문 10건이 몰렸을 때 1건만 성공. 한 옵션의 잠금이 다른 옵션의 주문을 막지 않는 것도 확인

- **[선착순 쿠폰의 비동기 발급과 배치 처리](docs/reports/first-come-coupon-issuance.md)**
  - 한 종류의 쿠폰에 **8초간 7,200건(초당 900건)** 신청이 몰리는 상황을 가정. 동기 발급은 같은 발급 수량 행에 쓰기 잠금이 몰려 응답 지연
  - Valkey에서 자리를 확보하고 Kafka에 요청을 저장한 뒤 응답. 발급 커밋을 기다리지 않고 7,200건 모두 접수
  - 비동기 발급에서도 단건 커밋으로 발급이 밀려 컨슈머에서 최대 50건씩 묶어 처리. **DB 커밋 7,200회 → 282회**
  - 같은 부하에서 접수 후 발급 완료 확인까지 p95 **27.90초 → 0.96초(약 97% 단축)**

- **[결제 승인 응답 유실과 복구 전략](docs/reports/payment-approval-recovery.md)**
  - PG에서 승인했어도 응답을 잃으면 주문에 결과를 남기지 못할 수 있어, 호출 전에 결제 시도를 DB에 저장
  - 응답이 없으면 PG에서 먼저 조회하고, 승인을 다시 요청해야 할 때만 같은 멱등키 사용
  - 재고 확보 시점부터 새 결제 시작은 기본 15분, 진행 중인 승인 결과 반영은 기본 30분까지 허용
  - 서버가 재시작해도 웹훅 없이 승인 결과 복구. 주문 종료 뒤 확인한 승인은 취소

- **[PG 거래 대사를 통한 승인·취소 불일치 탐지](docs/reports/payment-reconciliation.md)**
  - PG 관리자 화면에서 부분 취소하면 쇼핑몰에는 기존 결제 금액이 남을 수 있어, 결제 시도별로 쇼핑몰과 PG의 거래 기록을 대조
  - 2만원 결제 중 PG에만 반영된 1만원 부분 취소를 탐지. 주문 상태는 유지하고 불일치를 별도로 기록

- **[주문·결제의 분산 트랜잭션과 보상 처리](docs/reports/order-payment-and-compensation.md)**
  - 주문, 쿠폰, PG에서 각 단계가 따로 확정되므로 후속 단계가 실패하면 앞서 처리한 상태가 남을 수 있음
  - 주문 서비스가 재고 확보 → 쿠폰 예약 → PG 승인 → 쿠폰 사용 확정 순으로 조율(Saga). 카드 승인 거절 시 쿠폰 예약을 해제하고, 다른 카드로 결제할 수 있도록 재고는 주문 기한까지 유지
  - 승인 후 쿠폰 확정 거절을 재현. PG 취소 응답이 끊겨도 결제 취소·재고 반환·쿠폰 해제가 각각 한 번만 반영되는지 확인

- **[주문 알림의 비동기 처리와 분산 발송 제어](docs/reports/notification-dispatch.md)**
  - 업체 응답이 늦어도 결제 응답에 영향이 없도록 발송을 분리. Transactional Outbox에 결제와 함께 이벤트를 저장하고 Kafka 발행 실패 시 재시도
  - Kafka 컨슈머에서 이벤트 ID로 중복 처리 방지. 같은 이벤트를 세 번 전달해도 발송 작업은 한 건만 생성되는지 확인
  - 발송 워커는 DB에 등록된 작업을 SKIP LOCKED와 작업 임대(lease)로 분담
  - 여러 발송 워커가 Valkey에서 초당 200건의 공용 발송 한도를 공유

- **[OpenSearch 초기 색인과 변경 이벤트 동기화](docs/reports/opensearch-initial-indexing.md)**
  - Kafka의 최근 변경만 읽으면 오래 바뀌지 않은 상품이 빠질 수 있어 기존 상품을 모두 적재한 뒤 검색 별칭을 연결
  - 적재 중 쌓인 Kafka 변경을 이어서 반영. 상품 버전을 비교해 오래된 변경이 최신 문서를 덮어쓰지 않도록 처리
  - 적재에 실패한 인덱스는 공개되지 않고, 적재 후 반영한 가격 변경은 새 가격 조건으로 검색되는지 확인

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
