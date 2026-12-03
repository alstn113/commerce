# 로컬 인프라와 DB 소유권

데모는 Docker 컨테이너 여섯 개를 띄웁니다. MySQL은 인스턴스 하나에 논리 DB 다섯 개를 두고, Valkey는 용도에 따라 인스턴스 세 개로 나눕니다.

```mermaid
flowchart TB
    accTitle: 로컬 데모의 Docker 컨테이너 배치
    accDescr: MySQL 한 개, Kafka 한 개, OpenSearch 한 개, Valkey 세 개를 실행합니다. Valkey는 선착순과 요청 제한, 인기 순위, 기획전 캐시에 각각 사용합니다.
    subgraph data["업무 데이터 · 검색 · 메시징"]
        sql[("MySQL · 업무 DB 5개")]
        search[("OpenSearch · 상품 색인")]
        kafka@{ shape: h-cyl, label: "Kafka · 명령과 이벤트" }
    end
    subgraph memory["Valkey 인스턴스 3개"]
        queue["선착순 · 요청 제한"]
        ranking["인기 순위"]
        exhibition["기획전 캐시"]
    end
```

## 어느 서비스가 어느 DB를 쓰나요?

DB를 나누는 기준은 서비스입니다. 예를 들어 주문 서비스의 `core`, `infra`, `api`, `worker`, `boot`는 코드의 역할을 나눈 Gradle 모듈입니다. 모두 함께 하나의 주문 서비스(jar 하나)를 구성하고, 주문 서비스는 `order_db`를 사용합니다. 나중에 `boot`를 API용·worker용으로 쪼개 따로 띄워도 같은 DB에 연결합니다.

| 서비스 | 소유하는 MySQL DB | 그 밖에 쓰는 저장소 |
|---|---|---|
| order | `order_db` | — |
| coupon | `coupon_db` | Valkey로 선착순 발급을 제어합니다. |
| user | `user_db` | — |
| display | `display_db` | 전용 Valkey에 기획전 카드를 캐시합니다. |
| notification | `notification_db` | — |
| catalog | 없음 | 상품 검색은 OpenSearch, 인기 순위는 전용 Valkey를 씁니다. 가격·재고 원본은 order가 소유합니다. |
| gateway | 없음 | 요청 횟수는 coupon과 같은 Valkey 인스턴스에 저장합니다. |

다른 서비스의 데이터가 필요하면 HTTP로 조회하거나 Kafka 이벤트를 받아 반영합니다. 예를 들어 catalog는 상품 변경 이벤트로 검색 색인을 갱신하고, 검색 결과를 보여줄 때 order의 내부 API로 가격과 판매 상태를 확인합니다. [서비스 간 통신](02-containers.md) · [데이터 모델](04-data.md)

로컬 컨테이너를 띄우는 명령은 [데모 실행 안내](../local-development.md)에, AWS 배치 초안은 [배포 설계](05-deployment-aws.md)에 있습니다.
