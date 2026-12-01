# 아키텍처 문서 안내

> **결론:** 처음이면 01 → 02 → 03 순서로 읽고, 질문이 있으면 아래 「질문 → 문서」 표로 찾습니다.
> - 처음 보는 사람: 01 → 02 → 03
> - 코딩 에이전트: 02·06 (규칙 원문은 `.claude/rules/`)
> - 면접관: 01·03과 ADR(0002 결제 결과 불명, 0003 선착순 쿠폰)

**이 문서가 답하는 질문:** 어떤 질문을 어느 문서(절)에서 찾나, 낯선 용어는 무슨 뜻인가.

학습용 저장소입니다(실사용자 없음, 대규모 트래픽 커머스를 가정). 표기는 [트래픽 가정](../traffic-assumptions.md)과 같고, 추측은 `[판단]`, 확인 못 한 것은 「모호함」으로 적습니다.

## 1. 질문 → 문서

| 묻는 것 | 문서 | 다이어그램 |
|---|---|---|
| 누구·무엇과 통신하나, 어떤 사업인가 | [01-context](01-context.md) | flowchart(바깥 시스템) |
| 배포 단위·저장소·토픽은 무엇이고 누가 소유하나 | [02-containers](02-containers.md) | flowchart 2개(동기 HTTP·Kafka 토픽) |
| 한 요청이 시간 순으로 어디를 지나나 | [03-runtime](03-runtime.md) | sequenceDiagram 4개 |
| 데이터는 누가 갖고, 서비스 사이는 무엇으로 참조하나 | [04-data](04-data.md) | erDiagram(서비스별) |
| AWS에 놓으면 어디에 어떻게 놓나, 무엇이 모호한가 | [05-deployment-aws](05-deployment-aws.md), [ADR 0006](../adr/0006-aws-compute-ecs-fargate.md), [ADR 0009](../adr/0009-ecs-service-connect-for-internal-calls.md) | flowchart(VPC·AZ·서브넷) |
| 모든 서비스에 공통인 규칙은 | [06-crosscutting](06-crosscutting.md) | 없음 |
| 무엇을 얼마나 지키기로 했나, 오류 예산이 줄면 무엇을 멈추나 | [07-slo](07-slo.md), 실행과 화면은 [모니터링 안내](../../infra/monitoring/README.md) | 없음 |
| 왜 그렇게 정했나 | [ADR 목록](../adr/) | – |
| 엔드포인트·메시지 계약은 | [API 계약](../contracts/README.md) | Redoc(OpenAPI·서비스별 AsyncAPI) |

육하원칙으로 찾을 때: 누가 = 01·02, 무엇 = 02·04, 어디 = 02(코드 위치)·05(배치), 언제 = 03, 왜 = [ADR](../adr/)·06, 어떻게 = 03·06·규칙 문서, 얼마나(운영 목표) = 07.

## 2. 용어 — 이 문서들에 자주 나오는 말

| 용어 | 한 줄 정의 | 자세히 |
|---|---|---|
| 멱등 | 같은 요청을 두 번 받아도 결과가 한 번 받은 것과 같다. 재전송·중복 전달을 견디는 방법입니다 | [06](06-crosscutting.md) 1.1, [ADR 0002](../adr/0002-payment-result-unknown.md) |
| outbox | 상태 변경과 보낼 사건을 같은 DB 트랜잭션에 기록해 두고 나중에 따로 발행하는 표 | [04](04-data.md) 2절, [ADR 0001](../adr/0001-outbox-relay-bottleneck.md) |
| 릴레이 | outbox 행을 집어 Kafka로 발행하고, 발행이 확인된 행만 완료로 바꾸는 배치 | [ADR 0001](../adr/0001-outbox-relay-bottleneck.md), [0005](../adr/0005-outbox-claim-query.md) |
| 임대(lease) | 행에 만료 시각(`lease_until`)을 적어 한 인스턴스만 잠시 집게 하는 표시. 만료되면 다른 인스턴스가 다시 집습니다 | [ADR 0005](../adr/0005-outbox-claim-query.md) |
| 대사(reconciliation) | 우리 기록과 PG 기록을 맞춰 보고 어긋난 건을 바로잡는 일 | [03](03-runtime.md) 2절, [ADR 0002](../adr/0002-payment-result-unknown.md) |
| inbox | 받은 사건의 ID를 기록해 같은 사건을 두 번 반영하지 않게 하는 표(notification) | [04](04-data.md) 4절 |
| DLT | Dead Letter Topic. 처리할 수 없는 Kafka 메시지를 재시도 없이 옮겨 두는 `<토픽>.DLT` | [02](02-containers.md) 4절, [API 계약](../contracts/README.md) |
| JWKS | user가 공개하는 JWT 검증용 공개 키 목록(`/.well-known/jwks.json`) | [06](06-crosscutting.md) 1.2, [인증](../../.claude/rules/architecture-edge.md#인증) |
| 서킷 브레이커 | 외부 호출이 계속 실패하면 일정 시간 호출 자체를 막는 장치(Resilience4j) | [외부 호출 장애 처리](../../.claude/rules/architecture.md#외부-호출-장애-처리) |
| 웹훅 | PG가 결제 결과를 우리 쪽 주소(`POST /api/v1/webhooks/toss`)로 직접 알리는 호출 | [01](01-context.md) 2절, [03](03-runtime.md) 2절 |
| SLO·오류 예산 | SLO는 28일 창에서 지키기로 한 목표(좋은 사건의 비율)이고, 오류 예산은 `1 − 목표`로 나쁜 사건을 써도 되는 몫입니다. 예산이 빨리 줄면 알리고 바닥나면 위험한 배포를 멈춥니다 | [07](07-slo.md) |
| SKU | 구매 단위(상품 + 옵션 조합). 장바구니·주문·재고·가격의 기준입니다 | [01](01-context.md) 3절, [04](04-data.md) 2절 |

## 3. 쓰는 규칙

- 문서는 C4(Context·Container·Deployment)와 arc42(빌딩 블록·런타임·배포·횡단 관심사) 중 이 저장소 규모에 맞는 것만 골랐고, 다이어그램은 GitHub이 그리는 Mermaid뿐입니다. 이미 있는 내용(서비스·포트·토픽·코드 위치는 루트 [README](../../README.md), 규칙은 `.claude/rules/`, 결정은 `docs/adr/`)은 다시 쓰지 않고 링크합니다.
- 사실은 코드·설정·기존 문서에서 확인한 것만 씁니다. AWS 사실은 05에 URL과 함께 적고, 설계 선택은 `[판단]`으로 구분합니다.
- 같은 사실은 한 곳에만 씁니다. 서비스 토큰 공유의 한계는 06 「안 정한 것」, 가짜 PG와 복제 수 같은 배포 쪽 사실은 05, ECS 대 EKS는 [ADR 0006](../adr/0006-aws-compute-ecs-fargate.md)이 정본이고 나머지는 링크합니다.
- 서비스·토픽·테이블이 바뀌면 02·04를 같이 고칩니다(포트·토픽 표는 루트 README와 같은 값입니다).

<details>
<summary>참고: 계층별 아키텍처 대응</summary>

**계층(관점) 대응표**

| 계층 | 한 줄 정의 | 출처 | 이 저장소에서 맡는 곳 |
|---|---|---|---|
| Business | 무엇을 팔고 어떤 업무 흐름·규칙이 있나 | TOGAF 4도메인 | [01](01-context.md) 「사업 관점」, [03](03-runtime.md)(업무 흐름), [트래픽 가정](../traffic-assumptions.md) |
| Information (Data) | 데이터가 무엇이고 누가 소유하며 서비스 사이를 어떻게 잇나 | TOGAF 4도메인 | [04](04-data.md) |
| Application | 서비스(배포 단위)와 책임, 서로의 관계 | TOGAF 4도메인, C4 Container, arc42 빌딩 블록 | [02](02-containers.md) |
| Integration | 서비스 사이를 어떤 방식·계약으로 잇나(동기 호출, 토픽) | C4 관계, arc42 런타임 | [02](02-containers.md)의 토픽 표, [03](03-runtime.md), [전송 계약](../../.claude/rules/architecture-messaging.md#현재-전송-계약) |
| System (Technology) | 어떤 소프트웨어·플랫폼 위에서 도나 | TOGAF 4도메인 | [02](02-containers.md) 저장소 표, 버전은 `gradle/libs.versions.toml`, [빌드 구성](../../.claude/rules/architecture-build.md#빌드-구성-convention-plugin) |
| Deployment | 배포 단위가 어떤 노드·환경에 놓이나 | C4 Deployment, arc42 배포 뷰 | 로컬은 루트 README 「실행」, AWS는 [05](05-deployment-aws.md) |
| Cloud (AWS) | 클라우드 서비스·VPC·AZ·서브넷 배치 | AWS 아키텍처 다이어그램(VPC 상자 모양) | [05](05-deployment-aws.md), [ADR 0006](../adr/0006-aws-compute-ecs-fargate.md) |
| Security | 인증·인가·비밀·경계 | arc42 횡단 관심사 | [06](06-crosscutting.md) 요약, 규칙 원문은 [인증·gateway](../../.claude/rules/architecture-edge.md#인증) |

arc42 12개 절과의 대응: 소개·목표·위험은 루트 README, [트래픽 가정](../traffic-assumptions.md), 각 규칙 문서의 「알려진 한계」 표가 맡고, 품질 요구(운영 목표)는 [07](07-slo.md), 용어는 이 문서의 2절이 맡습니다. 제약·해결 전략 절은 만들지 않았습니다. 컨텍스트 = 01, 빌딩 블록 = 02, 런타임 = 03, 배포 = 05, 횡단 = 06, 결정 = [ADR](../adr/)입니다.

**따로 만들지 않은 관점**

| 관점 | 안 만든 이유 |
|---|---|
| 전사 비즈니스 아키텍처(조직·역량 지도·가치 흐름) | 전사 EA용이고 1인 학습 저장소에는 과합니다. 사업 설명은 01의 한 단락으로 충분합니다 |
| 통합(인터페이스 카탈로그) 별도 문서 | 서비스 7개의 호출·토픽이 02의 표 두 개로 다 보이고 계약은 규칙 문서와 [API 계약](../contracts/README.md)이 정본이라 중복입니다 |
| 보안(위협 모델·IAM 설계) 별도 문서 | 인증 규칙은 `architecture-edge.md`에 이미 있고, 06이 요약만 둡니다. 위협 모델은 실사용자가 없어 만들지 않았습니다 |
| 기술 표준 카탈로그 | 버전의 정본이 `libs.versions.toml`이라 문서를 두면 어긋납니다 |
| C4 Component·Code | 코드맵이 루트 README 「어디를 보면 되나」와 규칙 문서에 있습니다 |
| 환경(dev·staging·prod) 문서 | 프로필이 `local`·`test`뿐이고 배포한 적이 없습니다([05](05-deployment-aws.md) 「모호함」) |

**출처**

TOGAF는 원문 페이지가 로그인을 요구해 열지 못했고 분류 이름만 따랐습니다. C4는 [c4model.com](https://c4model.com/diagrams)(다이어그램 이름)과 [큐·토픽 표기](https://c4model.com/abstractions/queues-and-topics), arc42는 [docs.arc42.org](https://docs.arc42.org/home/)에서 확인했습니다.

</details>
