# HTTP와 Kafka 계약

[OpenAPI](openapi/)는 HTTP 요청과 응답, [AsyncAPI](asyncapi/)는 Kafka 채널과 송수신, [JSON Schema](schemas/)는 메시지 본문을 정의합니다. API나 메시지를 바꿀 때는 명세부터 수정합니다.

[API 명세 보기](https://alstn113.github.io/commerce/contracts/)에서 OpenAPI 또는 AsyncAPI를 선택한 뒤 서비스별 명세를 열 수 있습니다.

Node.js가 설치된 환경에서 저장소 루트의 아래 명령을 실행한 뒤 [계약 뷰어](index.html)를 브라우저에서 여세요. 명세를 고치면 명령을 다시 실행합니다. 뷰어가 CDN에서 Redoc을 불러오므로 인터넷 연결이 필요합니다.

```bash
bash scripts/bundle-contracts.sh
```

## HTTP API를 바꿀 때

1. 서비스의 OpenAPI 명세를 수정합니다. 업무 오류는 해당 응답에 HTTP 상태 코드와 본문의 `code`를 함께 적습니다.
2. 컨트롤러와 DTO를 맞추고 서비스 API 테스트를 실행합니다. 주문 API라면 `./gradlew :services:order:boot:integrationTest`를 실행합니다.
3. 명세와 구현을 함께 커밋합니다.

`RouteContractTest`는 컨트롤러와 명세의 경로 및 HTTP 메서드를 대조합니다. `ApiContract`는 서비스 API 테스트에서 응답 상태, 본문, `Content-Type`을 검사합니다. [검사 예외와 적용 범위](../../.claude/rules/contracts.md)

### 주문과 쿠폰을 연동할 때

| 상황 | 클라이언트의 다음 동작 |
|---|---|
| 주문서에서 결제하기 | 같은 주문서로 다시 요청하면 같은 `orderId`를 받습니다. 가격이 바뀌었거나 주문서가 만료되면 주문서를 다시 만듭니다. 주문을 만든 뒤 쿠폰 문제로 결제 준비가 실패하면 응답의 `orderId`로 결제 준비만 다시 요청합니다. |
| 결제 승인 중 `202 PAYMENT_UNKNOWN`, gateway `504`, 응답 유실 | `GET /api/v1/orders/{orderId}`로 기존 주문 상태를 확인합니다. 주문이 만료된 뒤에도 서버는 PG 결과를 확인해 늦은 승인을 취소합니다. |
| 선착순 쿠폰 행사 자리 조회 | `GET /api/v1/coupon-templates/{templateId}/entries/availability`는 로그인 없이 Valkey에서 남은 접수 자리를 조회합니다. `0`은 매진, `null`은 접수가 열려 있지 않다는 뜻입니다. |
| 선착순 쿠폰 응모에 `202` 응답 | Kafka가 발급 요청을 받았습니다. `GET /api/v1/coupon-templates/{templateId}/entries/me`에서 Valkey에 반영된 결과를 조회합니다. `NONE`이면 행사 화면에 표시할 결과가 아직 없습니다. |
| 주문 취소 응답을 받기 전에 연결이 끊김 | 같은 `Idempotency-Key`와 같은 본문으로 다시 요청하면 처음 처리한 환불액을 받습니다. |

오류 코드와 인증 조건은 [주문 명세](openapi/order.yaml)와 [쿠폰 명세](openapi/coupon.yaml)에서 확인하세요. [인증과 gateway 경계](../../.claude/rules/architecture-edge.md)

## Kafka 메시지를 바꿀 때

1. [본문 스키마](schemas/)를 수정합니다. 일반 채널은 원본 메시지를 발행하는 서비스가 정의합니다. DLT 채널은 실패한 메시지를 DLT로 보내는 서비스가 정의합니다. 다른 서비스는 `$ref`로 채널을 참조합니다.
2. 생산자와 소비자를 맞추고 [테스트용 메시지](../../tests/support/src/main/resources/contracts/)를 갱신합니다. 이전 생산자의 메시지는 `legacy/`에 보관합니다.
3. 계약 테스트와 변경한 모듈의 테스트를 실행합니다. 두 번째 명령은 order의 소비자 호환성 테스트입니다.

```bash
./gradlew :tests:system:test --tests '*MessageSchemaContractTest*' --tests '*AsyncApiParityTest*'
./gradlew :services:order:boot:integrationTest --tests '*ConsumerOpenModel*'
```

`MessageSchemaContractTest`는 테스트 메시지와 채널 주소를 검사합니다. `AsyncApiParityTest`는 발행 및 소비 토픽과 소비 그룹을 확인합니다. 실제로 보낸 키와 헤더는 생산자 테스트에서 확인합니다.

메시지는 서명 없이 발행합니다. 로컬·테스트에서는 Kafka를 인증 없이 실행합니다. 외부 환경의 발행 권한은 브로커에서 제한하도록 설계했습니다. 중복이나 순서가 바뀐 메시지의 처리 기준은 서비스별 소비 명세에 적습니다. [메시지 서명 설계 결정](../adr/0008-broker-auth-instead-of-message-signing.md) · [메시징 규칙](../../.claude/rules/architecture-messaging.md)

## 하위 호환

같은 버전에서 선택 필드를 추가할 수 있습니다. 소비자가 모르는 필드를 무시하고 자신이 아는 필드는 검증하는지 `ConsumerOpenModel` 테스트로 확인합니다. 지원하지 않는 `schemaVersion`의 메시지는 DLT로 보냅니다.

필드를 삭제하거나 이름, 타입, 의미를 바꾸는 경우와 필수 필드를 추가하거나 enum 값을 삭제하는 경우에는 소비자 전환 순서를 먼저 정합니다. v2라면 `schemaVersion`을 2로 올리고 `schemas/<토픽>/v2/`와 새 토픽 `<이름>.v2`를 사용합니다. 상품 이벤트의 `version`은 상품 색인에 반영할 순서를 정합니다. [버전 정책](../adr/0007-versioning.md)
