---
status: accepted
date: 2026-11-30
---

# 0007. 계약마다 버전을 두고, 이름을 바꾸는 쪽은 HTTP 경로와 캐시 키뿐이다

[← ADR 목록](../adr/) · [API 계약 안내](../contracts/README.md)

> **결론:** 바깥 HTTP는 `/api/v1/…`, 서비스 사이 호출은 `/internal/v1/…`입니다. Kafka 메시지는 본문에 `schemaVersion`(정수, 지금 1)을 두고 소비자가 모르는 값은 DLT로 보냅니다. 토픽 이름에는 버전을 붙이지 않고, 호환을 깨는 변경 때만 새 토픽 `<이름>.v2`를 만듭니다. Redis는 직렬화한 값을 담는 **캐시** 키에만 `v1` 세그먼트를 두고, 선착순 수량·대기열·랭킹 원본 같은 **상태** 키에는 두지 않습니다. 배포·운영·공개 이력이 없어 옛 경로·키·메시지는 이행 기간 없이 한 번에 바꿨습니다. **시험은 있고 운영 경험은 없습니다.**

## 배경과 문제 (Context and Problem Statement)

- 트래픽 단계: 단계와 무관. 계약을 깨는 변경이 처음 올 때 구분할 수단이 없다는 것이 문제입니다 `[가정]`
- 서비스 사이 계약이 세 곳에 있습니다. HTTP 경로(바깥·서비스 사이), Kafka 메시지(토픽 5개), Redis 값(캐시와 상태). 셋 다 버전이 없어서, 필드 의미를 바꾸거나 직렬화 모양을 바꾸면 옛 클라이언트·옛 소비자·옛 값을 읽는 새 코드가 말없이 오동작합니다.
- 메시지 본문은 DLT·outbox 행·로그에 그대로 남으므로 버전을 헤더에 두면 본문만 복사한 메시지는 스스로 버전을 말하지 못합니다. (처음에는 본문이 HMAC 서명 범위에 든다는 점도 이유였으나 [ADR 0008](0008-broker-auth-instead-of-message-signing.md)로 서명을 걷어 냈습니다.)

## 결정 기준 (Decision Drivers)

- 깨는 변경을 "알 수 없는 버전"으로 **명시적으로** 거절할 수 있을 것(오동작이 아니라 DLT·404)
- 메시지 본문 안에 있을 것(DLT·로그에 남아도 버전이 보임)
- 호환 변경(필드 추가)에는 이름을 바꾸지 않을 것
- 캐시는 버려도 되고 상태는 버리면 안 된다는 차이를 키 이름에서 지킬 것

## 고려한 선택지 (Considered Options)

- HTTP: A. URL 경로 `/api/v1` / B. 헤더(`Accept`·`API-Version`) / C. 버전 없음
- 서비스 경로 접두: D. gateway가 접두를 벗기고 서비스는 버전 없는 경로 / E. 서비스도 같은 전체 경로
- 메시지 버전 위치: F. 본문 `schemaVersion` / G. 헤더 / H. 토픽 이름만
- 토픽 이름: I. 처음부터 `-v1` 접미사 / J. 접미사 없음, 깨는 변경 때만 `.v2`
- Redis: K. 모든 키에 버전 / L. 캐시 키에만 버전 / M. 버전 없음, 배포 때 비움

## 결정 (Decision Outcome)

고른 선택지: A + E, F + J, L.

| 계약 | 규칙 |
|---|---|
| 바깥 HTTP | `/api/v1/…`. 컨트롤러·`SecurityConfig`·gateway의 `application.yml`(Path·요청 제한)·내부 클라이언트가 전체 경로를 씁니다 |
| 서비스 사이 HTTP | `/internal/v1/…`. 서비스 토큰 검사는 접두 `/internal/**`라 버전과 무관합니다. gateway는 여전히 `/internal`을 라우팅하지 않습니다 |
| 버전 없음 | `/.well-known/jwks.json`(표준 경로), `/dev/**`(개발용), `/actuator/**`·`/v3/api-docs`(운영 도구). PG 웹훅은 우리가 URL을 등록하는 바깥 API라 `/api/v1/webhooks/toss`입니다 |
| 메시지 | 모든 토픽의 본문 첫 필드 `schemaVersion`=1. 소비자는 없거나 1이 아니면 재시도 없이 DLT로 보냅니다(예외 한 종류로: notification·catalog는 각자의 `Invalid…Exception`, coupon·order는 `require`). 상품 사건의 `version`은 색인 순서용이라 따로 둡니다 |
| 토픽 이름 | 버전을 붙이지 않습니다. 호환을 깨는 변경 때만 새 토픽 `<이름>.v2`(DLT `<이름>.v2.DLT`)와 `schemaVersion`=2를 쓰고, 한 토픽에 두 메이저 버전을 섞지 않습니다 |
| 호환 규칙 | 선택 필드 추가는 같은 버전. 필수 필드 추가·삭제·이름·타입·의미 변경, enum 값 삭제는 새 버전. 받는 쪽은 모르는 필드를 무시합니다 |
| 캐시 키 | 직렬화한 값을 담는 캐시만 `<서비스>:<기능>:<캐시 이름>:v1…`. 상수 한 곳에서 관리합니다 |

이유:

- **경로에 버전, 서비스도 같은 경로.** 경로는 눈에 보이고 gateway 라우트·요청 제한·SLO의 `uri` 레이블·OpenAPI 스냅샷이 모두 경로를 키로 쓰므로 헤더보다 다루기 쉽습니다. gateway가 접두를 벗기면 서비스별 OpenAPI 스냅샷(`docs/contracts/openapi/<서비스>.yaml`)과 실제 호출 경로가 어긋나서, 서비스도 전체 경로를 갖는 쪽으로 했습니다.
- **본문 `schemaVersion`.** 본문에 두면 DLT·outbox 행·로그에 남은 메시지도 스스로 버전을 말합니다.
- **토픽 이름은 그대로.** 호환 변경이 대부분이라 이름에 `v1`을 박으면 그 뒤 모든 설정·DLT 이름·소비자 그룹·대시보드에 의미 없는 접미사가 퍼집니다. 깨는 변경이 오면 새 토픽을 만들어 소비자를 옮기는 방식이 일반적입니다. Confluent 문서(Schema Registry의 스키마 진화)가 호환되지 않는 변경에 대해 모든 클라이언트를 동시에 올리거나 새 토픽을 만들어 옮기는 방법을 설명합니다. 후자는 한 토픽에 호환 안 되는 두 스키마가 섞이지 않는 방법입니다(1곳, 토픽 이름 규칙은 다루지 않음). 이 저장소가 OpenSearch 색인을 `products-v<N>` + 별칭으로 두는 것도 같은 생각입니다. 깨는 모양은 새 이름으로 만들고 갈아탑니다.
- **캐시 키에만 버전.** 캐시는 코드가 정한 직렬화 모양을 담아서, 모양이 바뀌면 옛 값을 새 코드가 읽다 실패하거나 잘못 읽습니다. 키를 올리면 옛 키는 TTL로 사라지고 새 키는 미스로 시작해 다시 채웁니다. 상태 키는 그럴 수 없습니다.

### 버전을 붙이는 캐시와 붙이지 않는 상태

| 키 | 종류 | 버전 | 이유 |
|---|---|---|---|
| `display:exhibition:v1:<지면 ID>` | 지면 카드 캐시(본문 JSON, `allkeys-lru`, TTL 있음) | 붙임 | 잃어도 직접 조립합니다. 모양이 바뀌면 새 키가 미스로 채워집니다 |
| `catalog:ranking:{popular}:snapshot:v1` | 인기 TOP 스냅샷(본문 JSON, TTL 있음) | 붙임 | 5초마다 판매 버킷에서 다시 만듭니다. 해시 태그 `{popular}`는 그대로라 같은 슬롯입니다 |
| `fc:{<템플릿 ID>}:max·count·queue·passes·admit·seq·entries` | 선착순 수량·응모자·대기열·입장권 | 안 붙임 | 키가 바뀌면 옛 키의 당첨자·남은 수량과 새 키가 갈라져 초과·중복 발급이 납니다. 캐시처럼 버리고 다시 채울 수도 없고, 잃으면 접수를 닫고 DB 기준으로 다시 여는 절차가 필요합니다([ADR 0003](0003-first-come-coupon-loss.md)) |
| `catalog:ranking:{popular}:bucket:<n>`·`applied:<eventId>`·`meta`·`lock:*`·`rebuilding`·`tmp:*` | 랭킹 원본 버킷, 중복 제거 키, 재구축 표시, 락 | 안 붙임 | 원본 집계이고 `noeviction`입니다. 바꾸면 24시간 창이 비고 중복 제거 기록이 사라져 같은 사건이 두 번 더해집니다 |
| gateway 요청 제한 키, 프로세스 안 Caffeine 캐시 | 라이브러리 키, 인스턴스 로컬 | 해당 없음 | 키는 라이브러리가 정하고, 로컬 캐시는 배포로 사라져 버전이 섞일 수 없습니다 |

### 버전을 올리는 절차

| 대상 | 순서 |
|---|---|
| 바깥 `/api/v1` → `v2` | ① 새 컨트롤러에 `/api/v2/…`를 더하고 ② gateway의 `application.yml` 라우트·요청 제한과 `SecurityConfig`를 더한 뒤 ③ OpenAPI 스냅샷을 다시 뽑고 ④ 클라이언트가 옮겨 가면 `v1`을 지웁니다(그 사이 둘 다 열려 있음) |
| 내부 `/internal/v1` → `v2` | 제공하는 서비스가 `v2`를 더하고 → 부르는 서비스가 옮기고 → `v1`을 지웁니다 |
| 메시지 | ① 새 `schemas/<토픽>/v2/`와 fixture, `asyncapi.yaml`을 먼저 쓰고 ② 소비자가 새 토픽 `<이름>.v2`를 읽도록 배포하고 ③ 생산자가 두 토픽에 함께 발행하다가 ④ 소비자가 다 옮겨 가면 옛 토픽 발행을 멈추고 지웁니다. 같은 토픽에 `schemaVersion`을 섞지 않습니다 |
| 캐시 키 | 키의 버전 상수(`ExhibitionRedisKeys.SNAPSHOT_VERSION`·`RankingKeys.SNAPSHOT_VERSION`)를 올립니다. 옛 키는 TTL로 사라집니다 |

### 결과 (Consequences)

- 좋은 점: 깨는 변경이 오면 소비자는 오동작하지 않고 DLT로 내보내며 원인이 헤더에 남습니다. 경로·메시지·캐시의 버전을 코드·스키마·시험이 같이 고정합니다.
- 나쁜 점: 모든 경로 문자열이 길어졌고, 소비자 클래스마다 지원 버전 상수와 거절 경로가 있어 코드가 조금 늘었습니다. `/api/v2`를 더하는 동안 두 경로가 함께 열려 있어야 합니다.

### 확인 방법 (Confirmation)

- 경로: `services/gateway/app/src/test/kotlin/com/commerce/gateway/GatewayRoutesTest.kt`, 각 서비스 `app`의 `OpenApiSnapshotIT.kt`(스냅샷의 경로·보안 스키마, 예: `services/order/app/src/test/kotlin/com/commerce/order/OpenApiSnapshotIT.kt`), `services/gateway/app/src/test/kotlin/com/commerce/gateway/GatewayApiTest.kt`(`/internal` 404와 경로 우회 400)
- 메시지: `tests/system/src/test/kotlin/com/commerce/system/contract/MessageSchemaContractTest.kt`(fixture가 `schemaVersion` `const: 1`을 통과), 소비자 시험 `OrderEventMessageTest`·`OrderSaleMessageTest`·`ProductEventMessageTest`·`UsageCommandListenerTest`·`UsageResultMessageTest`(없거나 2면 거절), 통합 시험 `UsageCommandListenerIT`·`CouponReplyListenerIT`·`RankingConsumerIT`·`ProductIndexingIT`(DLT로 감)
- 캐시 키: `RedisExhibitionSnapshotIT`, `RankingSchedulerIT`, `display`·`catalog` 모듈의 `ExhibitionRedisKeys`·`RankingKeys` 사용 시험

## 선택지별 장단점 (Pros and Cons of the Options)

### A. URL 경로 / B. 헤더 / C. 없음

- A 좋음: 보이고, 라우트·제한·지표가 모두 경로를 키로 씁니다. 나쁨: 경로가 길어지고 `v2`를 더하는 동안 두 경로를 유지합니다.
- B 좋음: 경로가 그대로입니다. 나쁨: gateway 라우트·`uri` 레이블·캐시가 헤더를 따로 봐야 하고 브라우저·curl로 눈에 안 띕니다.
- C 나쁨: 깨는 변경을 구분할 수단이 없습니다.

### D. gateway가 접두를 벗김 / E. 서비스도 같은 경로

- D 좋음: 서비스 코드에 `v1`이 없습니다. 나쁨: OpenAPI 스냅샷·서비스 직접 호출·시험 경로가 gateway 경유 경로와 달라집니다.
- E 좋음: 한 경로가 gateway·서비스·스냅샷·시험에서 같습니다. 나쁨: 서비스마다 접두를 씁니다.

### F. 본문 / G. 헤더 / H. 토픽 이름만

- F 좋음: 메시지가 스스로 말합니다. 나쁨: 소비자가 파싱 뒤에야 압니다.
- G 나쁨: 본문과 따로 다녀서 DLT·로그에 남은 메시지는 버전을 잃습니다.
- H 나쁨: 호환 변경에도 이름을 바꿔야 하거나, 이름만으로는 DLT·재투입한 옛 메시지의 버전을 알 수 없습니다.

### I. 처음부터 `-v1` / J. 접미사 없음

- I 좋음: 이름만 보고 버전을 압니다. 나쁨: 호환 변경이 대부분인데 모든 곳에 접미사가 남고, 새 버전 때 이름을 바꾸는 부담은 J와 같습니다.
- J 좋음: 필요할 때만 이름을 바꿉니다. 나쁨: 깨는 변경 때 새 토픽의 파티션·그룹·DLT 선언을 같이 만들어야 합니다.

### K. 모든 키 / L. 캐시만 / M. 없음

- K 나쁨: 상태 키를 바꾸면 수량·대기열·집계가 갈라집니다.
- L 좋음: 버려도 되는 것만 이름이 바뀝니다. 나쁨: 키마다 캐시인지 상태인지 판정해야 합니다(위 표).
- M 나쁨: 모양이 바뀐 배포마다 사람이 Redis를 비워야 하고, 빠뜨리면 옛 값을 새 코드가 읽습니다.

## 한계와 더 볼 것 (More Information)

- 이번 도입은 이행 기간이 없습니다. 옛 경로·키·메시지를 한 번에 바꿨으므로, 옛 outbox 행이나 옛 Kafka 레코드가 남은 환경은 `schemaVersion`이 없어 DLT로 갑니다(빈 DB·빈 토픽에서 시작하면 해당 없음).
- `/api/v2`·`.v2` 토픽은 실제로 올려 본 적이 없어 위 절차는 시험하지 않았습니다. 스키마 레지스트리·Avro·날짜 버전은 쓰지 않았습니다.
- OpenAPI `info.version`(1.0.0)은 문서 개정 번호이고 경로 버전과 별개입니다.
- 코드 위치: `services/*/app/**/presentation/api/`, `services/gateway/app/src/main/resources/application.yml`, `services/*/infra/**/kafka/dto/`(생산자 `SCHEMA_VERSION`), `services/*/app/**/consumer/`(소비자 `SUPPORTED_SCHEMA_VERSION`), `services/display/infra/**/ExhibitionRedisKeys.kt`, `services/catalog/infra/**/RankingKeys.kt`
