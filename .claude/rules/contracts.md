---
paths:
  - "docs/contracts/**"
  - "**/presentation/api/**"
  - "**/presentation/consumer/**"
  - "tests/support/**/ApiContract.kt"
---

HTTP와 Kafka 계약의 원본은 `docs/contracts/`입니다. 새 계약은 명세를 먼저 정하고, 기존 계약의 오류를 고칠 때는 코드와 통합 테스트에서 의도한 동작을 확인합니다.

# API·메시지 계약

| 규칙 | 검사 방법 |
|---|---|
| **원본은 `docs/contracts/`입니다.** 동기 API는 `openapi/<서비스>.yaml`(OpenAPI 3.1.0), 메시지는 `asyncapi/<서비스>.yaml`(AsyncAPI 3.1.0)과 `schemas/<토픽>/v1/*.schema.json`(JSON Schema draft-07)입니다. 사람이 손으로 쓰고 코드에서 뽑지 않습니다. springdoc·swagger 애너테이션을 쓰지 않습니다. | `CodeRuleTest`·`ArchitectureTest`와 `RouteContractTest`가 막지 않는 것은 리뷰 |
| 경로, 인증, 응답 상태·본문·오류 코드, 메시지 토픽·키·본문·소비 그룹의 변경은 관련 명세부터 수정하고 생산자·소비자·컨트롤러를 맞춥니다. 기존 동작을 보여 주는 설명과 예시는 실제 구현을 확인한 뒤 수정합니다. | 아래 시험 |
| **경로·메서드는 서비스마다 `RouteContractTest`가 계약과 두 방향으로 대조합니다.** 컨트롤러에 있고 계약에 없거나, 계약에 있고 컨트롤러에 없으면 실패합니다. `/error`·`/dev/**`는 계약 밖입니다. 새 서비스는 이 시험을 둡니다. | `<서비스>/boot`의 `RouteContractTest` |
| **응답·요청 모양은 API 시험이 확인합니다.** `<서비스>IntegrationTest`의 `<서비스>Api`는 `Http(contract = ApiContract.of("<서비스>"))`로 만들고, 모든 호출의 상태·본문·`Content-Type`(요청은 서버가 받아들인 호출의 매개변수·본문)이 계약과 다르면 `API 계약 위반`으로 실패합니다. 계약에 없는 경로를 서버가 받아들여도 실패합니다. | `ApiContract`(`tests/support`), 서비스의 API 시험 |
| 상태 코드는 `ResponseEntity`로 정하고(`@ResponseStatus`·`@ApiResponse` 없음), 같은 상태를 계약에 적습니다. 연산마다 낼 수 있는 오류 상태와 `code`를 응답의 `enum`으로 적고, 본문은 `{code, field?}` 객체입니다(결제 결과를 돌려주는 연산은 `PaymentResponse`와 `anyOf`, 쿠폰 예약의 거절은 `UsageReply`). | API 시험의 계약 확인, 리뷰 |
| 계약에서 일부러 벗어나는 호출(없는 경로 404·405처럼 거절은 허용, 허용하지 않는 입력 형태를 서버가 받아들이는지 보는 시험)만 `Http.withoutContract()`로 뺍니다. 빼는 이유가 시험 이름이나 이웃 시험에 드러나야 합니다. | 리뷰 |
| 메시지는 채널을 **보내는 서비스의 문서**에 정의하고 받는 서비스는 `$ref`로 가리킵니다. 본문 모양은 `schemas/`가 정본이고 AsyncAPI 메시지의 `payload`는 이를 `$ref`합니다. 서비스마다 Kafka 연산(send·receive, 받는 그룹)이 코드의 `@KafkaListener`·발행 토픽과 같아야 합니다. | `AsyncApiParityTest`, `MessageSchemaContractTest` |
| 시험 fixture(`tests/support/src/main/resources/contracts/`)는 계약 명세가 아니라 명세를 통과하는지 확인하는 입력입니다. fixture를 고쳐서 계약을 대신하지 않습니다. | `MessageSchemaContractTest` |
| 하위 호환(선택 필드 추가만 같은 버전, `schemaVersion` 올림)은 [계약 README](../../docs/contracts/README.md)를 따릅니다. | 리뷰 |

## 응답 예시와 계약 화면 검증

- 예시는 스키마와 실제 HTTP 응답을 대조합니다. 성공과 변경에 중요한 오류를 대표로 고르고, 응답 상태, 오류 코드, `null`과 필드 생략의 차이까지 확인합니다. 실행에서 재현하지 못한 경우 DTO와 오류 매핑을 확인하고 검증 범위를 보고합니다. 식별자와 자격 증명에는 예제 값을 씁니다.
- 명세를 고치면 영향받은 계약 시험으로 경로·응답 또는 토픽·본문을 확인합니다. 뷰어나 참조 경로를 고치면 `bash scripts/bundle-contracts.sh`로 명세를 묶고, 로컬 HTML과 Pages의 하위 경로에서 두 명세 종류를 열어 봅니다. AsyncAPI의 `$ref`가 가리키는 공용 명세와 JSON Schema도 확인합니다.
