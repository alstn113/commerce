# Commerce

상품 검색부터 장바구니, 쿠폰 결제, 주문 취소까지 구현한 Kotlin·Spring Boot 커머스입니다. 대규모 트래픽을 가정한 학습 프로젝트로, 한정된 SKU 재고와 선착순 쿠폰에 요청이 몰릴 때의 동작과 결제 응답을 놓친 주문의 복구 과정을 로컬에서 재현합니다.

[로컬 데모 실행하기](docs/local-development.md) · [주문 한 건 따라가기](docs/architecture/03-runtime.md) · [API 명세 보기](https://alstn113.github.io/commerce/contracts/)

## 아키텍처

```mermaid
---
config:
  flowchart:
    nodeSpacing: 18
    rankSpacing: 42
---
flowchart TB
    accTitle: 커머스의 서비스와 외부 연동
    accDescr: gateway가 HTTP 요청을 여섯 서비스에 전달합니다. order-service와 coupon-service는 Kafka로 메시지를 보내고 받습니다. notification-service와 catalog-service는 Kafka 이벤트를 받습니다. order-service는 결제대행사를, notification-service는 외부 알림 서비스를 호출합니다.
    client["HTTP 클라이언트"] --> gw["gateway<br/>요청 전달과 제한"]
    gw --> users["user-service<br/>가입과 로그인"]
    gw --> catalog["catalog-service<br/>검색과 인기 순위"]
    gw --> orders["order-service<br/>상품·재고·주문·결제"]
    gw --> coupons["coupon-service<br/>쿠폰 발급과 사용"]
    gw --> notifications["notification-service<br/>알림 처리"]
    gw --> display["display-service<br/>기획전 관리와 조회"]

    kafka@{ shape: h-cyl, label: "Kafka" }
    catalog <-..-> kafka
    orders <-..-> kafka
    coupons <-..-> kafka
    notifications <-..-> kafka
    orders --> pg["결제대행사 (PG)"]
    notifications --> provider["외부 알림 서비스"]

    %% 여섯 서비스의 배치를 유지하며 Kafka에서 catalog와 notification으로만 화살표를 표시합니다.
    linkStyle 7,10 marker-end:none
    classDef caller fill:#ede9fe,color:#2e1065,stroke:#8b5cf6
    classDef service fill:#dbeafe,color:#172554,stroke:#3b82f6
    classDef infra fill:#d1fae5,color:#064e3b,stroke:#059669
    classDef external fill:#ffedd5,color:#7c2d12,stroke:#ea580c
    class client caller
    class gw,catalog,orders,users,display,coupons,notifications service
    class kafka infra
    class pg,provider external
```

실선은 HTTP 요청, 점선은 Kafka 메시지 전달을 나타냅니다. 주황색은 외부 연동입니다. 로컬 데모에서는 모의 PG와 모의 알림톡을 사용합니다. `display-service`는 상품 정보가 필요할 때 `order-service`의 내부 HTTP API를 호출합니다.

[서비스 간 호출과 이벤트](docs/architecture/02-containers.md) · [로컬 인프라 구성도와 DB 소유권](docs/architecture/local-infrastructure.md) · [서비스별 ERD](docs/architecture/04-data.md)

## 기술 스택

| 구분 | 기술 |
| --- | --- |
| 서버 | Kotlin, Java 25, Spring Boot 4, Spring Data JPA, Spring Cloud Gateway |
| 인프라 | MySQL 8.4, Kafka 4.1, Valkey 9, OpenSearch 3.9 |

## 더 읽기

| 궁금한 점                                                                      | 문서                                                                                            |
| ------------------------------------------------------------------------------ | ----------------------------------------------------------------------------------------------- |
| 각 서비스는 어떤 데이터를 소유하고 어떻게 통신하나? AWS에서는 어떻게 배치하나? | [아키텍처 안내](docs/architecture/README.md)                                                    |
| 결제 승인과 대사, 외부 알림 발송에는 어떤 제공자 계약과 한도가 적용되나?       | [PG 연동 계약](docs/payment-provider.md) · [외부 알림 연동 계약](docs/notification-provider.md) |
| 클라이언트가 호출하는 API와 서비스 간 메시지는 어떤 형식인가?                  | [API·메시지 계약](docs/contracts/README.md)                                                     |
| 어느 정도의 트래픽을 가정했고 실제로 어디까지 측정했나?                        | [트래픽 가정과 부하 시험 결과](docs/traffic-assumptions.md)                                     |
