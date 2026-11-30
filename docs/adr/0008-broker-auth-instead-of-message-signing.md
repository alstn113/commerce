---
status: accepted
date: 2026-11-30
---

# 0008. 메시지 서명 대신 브로커 인증·인가로 위조를 막는다

[← ADR 목록](../adr/) · [배치 설계: 05 AWS 배포 →](../architecture/05-deployment-aws.md)

> **결론:** `product-events`·`coupon-usage-commands`·`coupon-usage-results`에 붙이던 앱 수준 HMAC 서명(`x-internal-signature`)을 걷어 냅니다. 로컬·시험 Kafka는 평문·무인증이고, 운영은 TLS + MSK IAM 접근 제어로 「누가 어느 토픽에 쓰고 읽나」를 브로커가 정합니다. **AWS에 올려 보지 않았고 아래 정책은 설계 초안입니다.**

## 배경과 문제 (Context and Problem Statement)

- 세 토픽의 발행자는 `commerce.internal-service-token`에서 키를 받아 `토픽\n키\n본문`에 HMAC-SHA256을 붙이고, 소비자가 다시 구해 비교했습니다. 서비스 3개에 같은 서명기와 시험이 복사돼 있었고(`HmacMessageSigner` ×3), 서명이 틀린 레코드는 DLT 분기를 따로 탔습니다.
- 같은 쓰기 통제가 없는 토픽(`order-events`, `coupon-issue-requests`)이 이미 두 개 있어 「서명 있는 토픽만 안전」이라는 구분이 일관되지 않습니다.
- 운영 배치는 MSK입니다([05](../architecture/05-deployment-aws.md)). MSK에 쓰고 읽으려면 클라이언트가 브로커에 인증해야 하고, 그 신원에 토픽 단위 권한을 줄 수 있습니다. 앱이 같은 일을 한 번 더 하는 셈이었습니다.
- 서명 키가 서비스 토큰이라 토큰이 새면 `/internal/**`과 서명이 함께 뚫렸습니다([알려진 한계](../../.claude/rules/architecture-edge.md#알려진-한계)).

## 결정 기준 (Decision Drivers)

- 위조 레코드를 막는 곳이 한 곳이고 토픽마다 같을 것
- 로컬·시험은 인증 설정 없이 컨테이너 하나로 돌 것
- 서비스마다 복사한 서명 코드·벡터·DLT 분기를 줄일 것

## 고려한 선택지 (Considered Options)

- **A. 앱 HMAC 서명을 유지한다.** 좋음: 브로커 설정과 무관하게 위조 레코드를 소비자가 거절. 나쁨: 코드 복사, 서명 키가 서비스 토큰과 같아 회전 불가, 서명 없는 토픽 두 개는 어차피 브로커 통제에 기댐.
- **B. 서명을 걷고 브로커 인증·인가에 맡긴다.** 좋음: 한 곳에서 토픽별 권한, 앱 코드·시험 감소, 로컬은 평문. 나쁨: 로컬·시험에서는 위조를 막지 못함(개발 환경이라 받아들임), 운영 정책을 IaC에 직접 써야 함.
- **C. 메시지 서명을 서비스별 키(비대칭)로 바꾼다.** 좋음: 발행자 구분이 됨. 나쁨: 키 배포·회전 장치가 새로 생기고 학습 프로젝트에 과함.

## 결정 (Decision Outcome)

고른 선택지: "B". 이유: 위조 방지는 신원을 아는 쪽(브로커)이 하는 것이 맞고, 앱 서명은 같은 일을 서비스 토큰 하나로 흉내 낸 것이었습니다. A는 두 곳이 어긋날 수 있고, C는 얻는 것에 비해 운영 장치가 큽니다.

- 로컬·시험(`local`·`test` 프로필과 Testcontainers): Kafka는 평문·무인증입니다(`localhost:9092`).
- 운영(MSK): 클라이언트 접속은 TLS이고 인증·인가는 IAM 접근 제어입니다. **IAM 접근 제어에서는 Kafka ACL이 IAM 신원에 효과가 없고(ACL API는 불러도 무효) 인가는 IAM 정책이 합니다**([MSK IAM 접근 제어](https://docs.aws.amazon.com/msk/latest/developerguide/iam-access-control.html), 직접 확인). SASL/SCRAM·mTLS로 바꾸면 그때는 ACL을 씁니다.
- 서비스마다 ECS 태스크 역할(IAM 역할) 하나를 두고, 아래 표대로만 정책을 줍니다. 필요한 액션은 [사용 사례 표](https://docs.aws.amazon.com/msk/latest/developerguide/iam-access-control-use-cases.html)에서 직접 확인했습니다.
  - 쓰기: `kafka-cluster:Connect`·`DescribeTopic`·`WriteData`. 멱등 프로듀서(Spring Kafka 기본)이면 `kafka-cluster:WriteDataIdempotently`(클러스터 리소스)를 더합니다.
  - 읽기: `kafka-cluster:Connect`·`DescribeTopic`·`ReadData`·`DescribeGroup`·`AlterGroup`(그룹 리소스는 아래 소비 그룹).
  - 토픽 만들기(`CreateTopic`)와 설정 변경은 서비스 역할에 주지 않습니다. 토픽은 IaC가 만듭니다([05](../architecture/05-deployment-aws.md)).

| 토픽 | 쓰기(역할) | 읽기(역할 · 소비 그룹) |
|---|---|---|
| `order-events` | order | notification · `notification`, catalog · `catalog-ranking` |
| `order-events.DLT` | notification | 사람(운영 도구) |
| `order-events.catalog-ranking.DLT` | catalog | 사람(운영 도구) |
| `product-events` | order | catalog · `catalog-indexer` |
| `product-events.DLT` | catalog | 사람(운영 도구) |
| `coupon-usage-commands` | order | coupon · `coupon-usage` |
| `coupon-usage-commands.DLT` | coupon | 사람(운영 도구) |
| `coupon-usage-results` | coupon | order · `order-coupon-results` |
| `coupon-usage-results.DLT` | order | 사람(운영 도구) |
| `coupon-issue-requests` | coupon | coupon · `coupon-issuer` |
| `coupon-issue-requests.DLT` | coupon | 사람(운영 도구) |

표는 [asyncapi.yaml](../contracts/asyncapi.yaml)의 발행·소비 선언과 같습니다. 서비스 역할은 위 열의 토픽 외에는 쓰지도 읽지도 못해야 합니다. 예를 들어 notification은 `product-events`를 읽을 수 없고, catalog는 `coupon-usage-commands`에 쓸 수 없습니다.

### 결과 (Consequences)

- 좋은 점: 서명기·서명 시험·벡터·DLT의 「서명 오류」 분기가 사라지고(서비스 3곳), 서비스 토큰은 `/internal/**` 헤더에만 씁니다(검색 커서 서명도 같은 변경에서 걷었음).
- 나쁜 점: 로컬·시험에서는 아무 프로세스나 토픽에 쓸 수 있습니다. 운영에서도 브로커 권한을 가진 역할이 새면 위조가 가능하고, 그 방어는 IAM 정책과 태스크 역할 분리뿐입니다. 레코드 하나만으로는 누가 보냈는지 앱이 확인할 수 없습니다.
- 남는 소비자 검증: 키·본문이 없는 레코드와 범위·형식이 틀린 본문은 여전히 재시도 없이 DLT로 갑니다(서명과 무관한 방어).

### 확인 방법 (Confirmation)

- 코드: `HmacMessageSigner`·`MessageSigner`·`MessageSignature`가 없고 소스·설정에 `x-internal-signature`가 없습니다(문서의 설명은 제외).
- 시험: `UsageCommandListenerIT`·`CouponReplyListenerIT`·`ProductIndexingIT`는 서명 없이 발행한 레코드로 같은 흐름을 돕니다. 계약은 `MessageSchemaContractTest`.
- 운영 정책: 위 표대로 IAM 정책을 만들었는지는 AWS에 올려 보기 전에는 확인할 수 없습니다(이 저장소에 IaC 없음).

## 한계와 더 볼 것 (More Information)

- 이 결정은 「위조 레코드」만 다룹니다. 재전송·순서 뒤바뀜은 멱등 처리와 `version`이 막고, 이 결정과 무관합니다.
- 같은 토큰을 키로 쓰던 catalog 검색 커서 서명(`HmacCursorSigner`)도 걷었습니다. 대신 서버가 길을 정합니다: DB 커서는 검색이 실제로 안 될 때만 받고, 검색이 정상인데 DB 커서가 오면 400 `INVALID_CURSOR`입니다(`SearchProductsService`).
- MSK Serverless에서의 IAM 접속과 Spring Kafka 설정(`sasl.mechanism=AWS_MSK_IAM`)은 확인하지 못했습니다.
- 서명 코드 위치(삭제됨): order·coupon·catalog의 `HmacMessageSigner`, 리스너 `verifySignature`. 처음 도입한 이유는 [ADR 0007](0007-versioning.md)의 버전 헤더 논의에 남아 있습니다.
