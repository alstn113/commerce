# HTTP·Kafka 계약

HTTP 경로와 응답은 [OpenAPI](openapi/), Kafka 채널과 송수신 연산은 [AsyncAPI](asyncapi/), 메시지 본문은 [JSON Schema](schemas/)에서 정의합니다. API나 메시지를 바꿀 때는 해당 계약부터 수정합니다.

저장소 루트에서 아래 명령을 실행한 뒤 [계약 뷰어](http://localhost:4001/contracts/)에서 서비스와 계약 종류를 고르세요. 뷰어는 인터넷 연결이 필요합니다. 실제 HTTP 요청은 gateway로 보냅니다.

```bash
python3 -m http.server 4001 --bind 127.0.0.1 -d docs
```

## HTTP API를 바꿀 때

1. 서비스의 OpenAPI 파일에서 경로, 인증 조건, 요청과 응답을 수정합니다. 업무 오류는 해당 연산의 응답에 상태 코드와 `code`를 함께 적습니다.
2. 컨트롤러와 DTO를 수정하고 바뀐 동작을 API 테스트로 확인합니다. 예를 들어 주문 API를 바꿨다면 `./gradlew :services:order:boot:integrationTest`를 실행합니다.
3. 계약과 구현을 함께 커밋합니다.

`RouteContractTest`는 컨트롤러와 명세의 경로·메서드를 양방향으로 대조합니다. `/error`와 `/dev/**`는 검사 대상에서 제외합니다. `ApiContract`는 서비스 API 테스트에서 받은 응답의 상태, 본문, `Content-Type`을 검사합니다. 4xx 응답을 받으면 요청 검증은 건너뜁니다. 일부 테스트는 잘못된 입력을 의도적으로 보내기 때문입니다. gateway를 거치는 E2E 테스트에는 이 검증이 적용되지 않습니다. [테스트별 검사 범위와 예외](../../.claude/rules/contracts.md)

### 주문·쿠폰을 연동할 때

| 상황 | 클라이언트의 다음 동작 |
|---|---|
| 주문서에서 결제하기 | 같은 주문서로 다시 요청하면 같은 `orderId`를 받습니다. 가격이 바뀌었거나 주문서가 만료되면 주문서를 다시 만듭니다. 주문을 만든 뒤 쿠폰 문제로 결제 준비가 실패하면 응답의 `orderId`로 결제 준비만 다시 요청합니다. |
| 결제 승인 요청에 `202 PAYMENT_UNKNOWN` 응답 | 서버가 PG의 승인 결과를 확인하는 동안 `GET /api/v1/orders/{orderId}`로 주문 상태를 조회합니다. |
| 선착순 쿠폰 응모에 `202` 응답 | 서버가 발급 요청을 접수했습니다. `GET /api/v1/coupon-templates/{templateId}/entries/me`로 발급 결과를 조회합니다. |
| 주문 취소 응답을 받기 전에 연결이 끊김 | 같은 `Idempotency-Key`와 같은 본문으로 다시 요청하면 처음 처리한 환불액을 받습니다. |

[주문 계약](openapi/order.yaml)과 [쿠폰 계약](openapi/coupon.yaml)에 요청 예외와 오류 코드가 있습니다. 상품 목록과 상세 정보는 누구나 조회할 수 있습니다. 운영자용 상품 목록(`GET /api/v1/admin/products`)과 SKU 재고 조회(`GET /api/v1/products/{productId}/skus`)는 JWT의 `roles`에 `ADMIN`이 있어야 합니다. 서비스 간 `/internal/v1/**` 요청은 `X-Internal-Service-Token`으로 인증합니다. [인증과 gateway 경계](../../.claude/rules/architecture-edge.md)

## Kafka 메시지를 바꿀 때

1. [본문 스키마](schemas/)를 수정합니다. 채널이나 송수신 연산도 달라진다면 보내는 서비스의 AsyncAPI에 채널을 정의하고 받는 서비스에서 `$ref`로 참조합니다.
2. 생산자와 소비자를 수정하고 [테스트용 메시지](../../tests/support/src/main/resources/contracts/)를 갱신합니다. 이전 생산자의 메시지는 `legacy/`에 보관합니다.
3. 아래 테스트와 변경한 모듈의 테스트를 실행합니다. 두 번째 명령은 order가 메시지를 소비할 때 쓰는 예입니다.

```bash
./gradlew :tests:system:test --tests '*MessageSchemaContractTest*' --tests '*AsyncApiParityTest*'
./gradlew :services:order:boot:integrationTest --tests '*ConsumerOpenModel*'
```

`MessageSchemaContractTest`는 테스트 메시지 본문과 채널 주소를, `AsyncApiParityTest`는 발행 토픽과 소비 토픽·그룹을 검사합니다. 발행 방식을 바꾸면 검사기가 새 호출도 인식하는지 확인하세요. 실제 발행 키와 헤더는 생산자 테스트에서 확인합니다.

## 하위 호환

같은 버전에는 선택 필드를 추가할 수 있습니다. 소비자가 처음 보는 필드를 무시하는지는 `ConsumerOpenModel` 테스트로 확인합니다. 필드를 삭제하거나 이름·타입·의미를 바꿀 때, 필수 필드를 추가하거나 enum 값을 삭제할 때는 소비자 전환 순서를 먼저 정합니다. 예를 들어 v2로 전환할 때는 본문의 `schemaVersion`을 2로 올리고 `schemas/<토픽>/v2/`와 새 토픽 `<이름>.v2`를 사용합니다. 상품 이벤트의 `version`은 색인 순서를 정하는 값입니다. [버전 정책과 결정 근거](../adr/0007-versioning.md)
