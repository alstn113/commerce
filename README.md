# Commerce

## 실험

한 행사에 초당 900건을 8초간 보내 동기 발급, 비동기 단건, 비동기 배치의 응답과 DB 발급 시간을 비교합니다.

[재현 방법](tests/load/checks/first-come-three-way.md#실행) · [측정 기준](tests/load/checks/first-come-three-way.md#측정-기준)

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
    accTitle: 커머스 서비스와 Kafka 연결
    accDescr: HTTP 클라이언트의 요청을 gateway가 여섯 서비스에 전달합니다. order와 coupon은 Kafka로 메시지를 보내고 받으며, notification과 catalog는 업무 이벤트를 구독합니다.
    client["HTTP 클라이언트"] --> gw["gateway<br/>요청 전달과 제한"]
    gw --> catalog["catalog<br/>검색과 인기 순위"]
    gw --> orders["order<br/>상품과 재고<br/>주문과 결제"]
    gw --> users["user<br/>가입과 로그인"]
    gw --> display["display<br/>기획전 관리와 조회"]
    gw --> coupons["coupon<br/>쿠폰 발급과 사용"]
    gw --> notifications["notification<br/>주문 알림 발송"]

    kafka@{ shape: h-cyl, label: "Kafka" }
    catalog <-.-> kafka
    orders <-.-> kafka
    coupons <-.-> kafka
    notifications <-.-> kafka

    %% 여섯 서비스를 같은 줄에 두고 Kafka에서 구독 서비스로 향하는 화살표만 표시합니다.
    linkStyle 7,10 marker-end:none
    classDef infra fill:#dbeafe,color:#172554,stroke:#3b82f6
    class kafka infra
```

실선은 HTTP 요청, 점선은 Kafka 메시지 전달을 나타냅니다. `display`는 상품 정보가 필요할 때 `order`의 내부 HTTP API를 호출합니다.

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
