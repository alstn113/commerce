# 아키텍처 문서 안내

처음이라면 [서비스 구성](02-containers.md)에서 각 서비스가 맡은 일을 확인하고, [주문·결제 흐름](03-runtime.md)에서 요청 하나를 따라가 보세요. 데모를 띄우려면 [로컬 실행 안내](../local-development.md)를 보세요.

## 1. 질문 → 문서

| 궁금한 점 | 읽을 문서 |
|---|---|
| 구매자·관리자·외부 업체는 어디서 만납니까? | [시스템 경계](01-context.md) |
| 로컬 MySQL은 몇 개이고, 서비스마다 어느 DB를 씁니까? | [로컬 인프라와 DB 소유권](local-infrastructure.md) |
| 어떤 서비스가 HTTP로 호출하고 Kafka로 발행합니까? | [서비스 구성과 통신](02-containers.md) |
| 결제 응답이 끊기면 주문과 재고는 어떻게 됩니까? | [런타임 흐름](03-runtime.md) · [결제 결과 대사 결정](../adr/0002-payment-result-unknown.md) |
| 재고·쿠폰의 원본은 어느 테이블입니까? 캐시는 어떻게 복구합니까? | [데이터 모델과 서비스별 ERD](04-data.md) |
| 실패나 중복 전달에 서비스가 어떻게 대응합니까? | [서비스 공통 규칙](06-crosscutting.md) · [설계 결정 기록](../adr/) |
| 응답·메시지의 필드와 오류 코드는 어디서 확인합니까? | [API·메시지 계약](../contracts/README.md) |
| 어느 정도의 부하를 가정합니까? 장애를 어떻게 판단하고 원인을 찾습니까? | [트래픽 가정과 측정](../traffic-assumptions.md) · [SLO와 오류 예산](07-slo.md) · [운영 관측](08-observability.md) · [모니터링 실행 안내](../../infra/monitoring/README.md) |
| AWS에 배포하려면 무엇을 검증해야 합니까? | [AWS 배포 초안](05-deployment-aws.md) · [Fargate 선택](../adr/0006-aws-compute-ecs-fargate.md) · [서비스 간 통신](../adr/0009-ecs-service-connect-for-internal-calls.md) |

## 2. 용어 — 이 문서들에 자주 나오는 말

| 용어 | 한 줄 정의 | 자세히 |
|---|---|---|
| 멱등 | 같은 요청이나 메시지를 다시 처리해도 결과가 한 번 처리했을 때와 같은 성질 | [06](06-crosscutting.md) 1.1, [ADR 0002](../adr/0002-payment-result-unknown.md) |
| outbox | 보낼 이벤트나 명령을 업무 변경과 같은 DB 트랜잭션에 기록하는 테이블입니다. 릴레이가 그 행을 발행합니다 | [order 데이터 모델](data-model/order.md), [ADR 0001](../adr/0001-outbox-relay-bottleneck.md) |
| 릴레이 | outbox 행을 집어 Kafka로 발행하고, 발행이 확인된 행만 완료로 바꾸는 배치 | [ADR 0001](../adr/0001-outbox-relay-bottleneck.md), [0005](../adr/0005-outbox-claim-query.md) |
| 임대(lease) | 행에 만료 시각(`lease_until`)을 적어 한 인스턴스만 잠시 집게 하는 표시. 만료되면 다른 인스턴스가 다시 집습니다 | [ADR 0005](../adr/0005-outbox-claim-query.md) |
| 대사(reconciliation) | 주문 서비스와 PG의 결제 기록을 대조해 차이를 바로잡는 작업 | [03](03-runtime.md) 2절, [ADR 0002](../adr/0002-payment-result-unknown.md) |
| inbox | 받은 이벤트의 ID를 기록해 중복 반영을 막는 테이블입니다 | [notification 데이터 모델](data-model/notification.md) |
| DLT | Dead Letter Topic. 처리할 수 없는 Kafka 메시지를 재시도 없이 옮겨 두는 `<토픽>.DLT` | [02](02-containers.md) 4절, [API 계약](../contracts/README.md) |
| JWKS | user가 공개하는 JWT 검증용 공개 키 목록(`/.well-known/jwks.json`) | [06](06-crosscutting.md) 1.2, [인증](../../.claude/rules/architecture-edge.md#인증) |
| 서킷 브레이커 | 외부 호출이 계속 실패하면 일정 시간 호출 자체를 막는 장치(Resilience4j) | [외부 호출 장애 처리](../../.claude/rules/architecture.md#외부-호출-장애-처리) |
| 웹훅 | PG가 결제 결과를 우리 쪽 주소(`POST /api/v1/webhooks/toss`)로 직접 알리는 호출 | [01](01-context.md) 2절, [03](03-runtime.md) 2절 |
| SLO·오류 예산 | SLO는 28일 창에서 지키기로 한 목표 비율입니다. 좋은 사건이 차지하는 비율로 달성 여부를 판단합니다. 오류 예산은 허용하는 실패 비율로, `1 − 목표`입니다. 예산이 빨리 줄면 알리고 바닥나면 위험한 배포를 멈춥니다 | [07](07-slo.md) |
| SKU | 상품의 옵션 조합별 판매 단위입니다. 장바구니·주문·재고·가격의 기준입니다 | [order 데이터 모델](data-model/order.md) |

## 3. 쓰는 규칙

- 서비스 경계, 데이터 소유권, 장애 시 동작이 바뀌면 해당 그림과 설명을 함께 고칩니다.
- 인터페이스는 [계약](../contracts/README.md)에, 선택한 이유와 재검토 조건은 [ADR](../adr/)에 기록합니다. 다른 문서에는 원본 링크를 둡니다.
- 운영 규모와 AWS 배치는 가정으로 표시합니다. 측정값에는 재현 조건과 결과를 연결합니다.
