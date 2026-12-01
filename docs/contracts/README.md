# API 계약

**계약이 원본이고 코드가 따릅니다.** 동기 HTTP API는 `openapi/<서비스>.yaml`, Kafka 메시지는 `asyncapi/<서비스>.yaml`과 `schemas/`에 손으로 쓰고, 구현이 계약에서 벗어나면 시험이 실패합니다. 코드에서 문서를 뽑지 않습니다(springdoc을 쓰지 않음).

```bash
cd <저장소 루트>
python3 -m http.server 4001 -d docs
```

`http://localhost:4001/contracts/`를 엽니다. 탭이 둘이고(OpenAPI·AsyncAPI) 서비스 버튼으로 문서를 바꿉니다. 주소로는 `?view=openapi&svc=coupon`, `?view=asyncapi&svc=order`처럼 엽니다. Redoc(CDN 고정 버전, 인터넷 필요)으로 그리는 읽기 전용 화면이라 요청을 직접 보내 보려면 gateway에 `curl`이나 `.http` 파일을 씁니다. `file://`로 열면 뷰어 대신 이 실행 안내만 뜹니다.

## 무엇이 원본이고 무엇이 지키나

| 계약 | 원본(`docs/contracts/`) | 지키는 시험 |
|---|---|---|
| 동기 HTTP API(서비스 6개) | `openapi/<서비스>.yaml`(OpenAPI 3.1.0): 경로·메서드·매개변수·요청 본문·성공과 오류 응답(상태 코드, 본문 모양, 오류 `code`)·보안 | **경로 일치**: 서비스마다 `<서비스>/app`의 `RouteContractTest`가 컨트롤러의 (메서드, 경로)와 계약을 두 방향으로 대조합니다(`/error`·`/dev/**`는 계약 밖). **응답·요청 일치**: API 시험의 모든 호출이 `Http`를 거치며, 서비스의 `<서비스>Api`는 `ApiContract`로 호출마다 계약을 확인합니다 |
| Kafka 메시지(서비스 4개) | `asyncapi/<서비스>.yaml`(AsyncAPI 3.1.0, 서비스가 보내고 받는 연산만), 공유 조각 `asyncapi/shared.yaml`, 본문은 `schemas/<토픽>/v1/*.schema.json`(JSON Schema draft-07) | `MessageSchemaContractTest`: 시험 fixture를 스키마로 검증하고 채널 주소를 코드 상수와 대조합니다. `AsyncApiParityTest`: 서비스의 `@KafkaListener`(토픽·그룹)와 발행 토픽이 문서의 receive·send 연산과 같은지 봅니다. 소비자 서비스의 `ConsumerOpenModelIT`(`order`·`coupon`·`notification`)와 `ConsumerOpenModelTest`(`catalog`, Spring 컨텍스트 없는 단위 시험): 소비자가 모르는 필드를 무시하는지 확인합니다 |

`tests/support/src/main/resources/contracts/<토픽>/v1/`의 JSON은 **시험 fixture**입니다(실제 메시지 예시이고 `Contracts.fixture`로 읽음). 계약 명세는 이 폴더(`docs/contracts/`)의 YAML·스키마이고, fixture는 명세를 통과하는지 시험으로 확인하는 입력일 뿐 원본이 아닙니다.

### 응답·요청 일치가 보는 것

`ApiContract`는 `swagger-request-validator` 계열의 `com.atlassian.oai:openapi-request-validator-core`(3.0.0, 2026-05)로 호출마다 아래를 확인합니다. 어긋나면 `API 계약 위반: <메서드> <경로> → <상태>`와 어긋난 곳이 시험 실패로 나옵니다.

- 경로·메서드가 계약에 있는지. 없는 경로·메서드를 서버가 거절(401·403·404·405)하면 계약대로이고, 받아들이면 위반입니다.
- 응답 상태가 그 연산에 적혀 있는지, 본문이 그 상태의 스키마(필수 속성·타입·enum·형식, 적지 않은 속성 포함)와 같은지, 응답 `Content-Type`이 적힌 것인지.
- 요청: 서버가 받아들인(4xx가 아닌) 호출만 매개변수·본문·보안 헤더가 계약대로인지 봅니다. 일부러 잘못 보내 4xx를 받는 시험의 요청은 보지 않습니다.
- 계약 밖으로 일부러 부르는 호출(허용하지 않는 입력 형태를 서버가 너그럽게 받는지 보는 시험 등)은 `Http.withoutContract()`로 뺍니다. 쓸 때는 이유가 시험 이름이나 인접 시험에 드러나야 합니다.

다른 `Http` 인스턴스(e2e의 gateway 호출, 가짜 PG·외부 컨테이너 호출)는 계약을 확인하지 않습니다.

## 서비스별 공개 범위

OpenAPI의 서비스 6개가 어떻게 열려 있는지입니다(gateway는 계약 대상이 아님). 규칙의 원문은 [인증·gateway·서버 분리](../../.claude/rules/architecture-edge.md)입니다.

| 서비스 | 토큰 없이 여는 경로 | 인증 | gateway 경유 | `/internal` 포함 |
|---|---|---|---|---|
| order | `GET /api/v1/products`·`/api/v1/products/*`, `POST /api/v1/webhooks/toss` | JWT. 상품·SKU 등록·수정·삭제는 `ADMIN`, `/internal/**`은 서비스 토큰 | 예(`/api/v1/orders/**`·`/api/v1/checkouts/**`·`/api/v1/cart/**`·`/api/v1/products…`·`/api/v1/webhooks/toss`) | 예 |
| coupon | 없음 | JWT. `POST /api/v1/coupon-templates`는 `ADMIN`, `/internal/**`은 서비스 토큰 | 예(`/api/v1/coupon-templates/**`·`/api/v1/users/me/coupons`) | 예 |
| notification | 없음 | JWT | 예(`GET /api/v1/users/me/notifications`) | 아니오 |
| user | `POST /api/v1/users`, `POST /api/v1/auth/tokens`, `GET /.well-known/jwks.json` | `GET /api/v1/users/me`만 JWT | 예(네 경로 모두) | 아니오 |
| catalog | `GET /api/v1/catalog/search`·`/api/v1/catalog/popular` | 없음(JWT를 쓰지 않음) | 예(두 경로 모두 GET만) | 아니오 |
| display | `GET /api/v1/display/exhibitions/*` | `/api/v1/display/admin/**`는 `ADMIN` JWT | 예(`/api/v1/display/exhibitions/*`·`/api/v1/display/admin/**`) | 아니오 |

- 보안 스키마는 둘입니다. `userJwt`(user 서비스가 발급한 Bearer JWT, 관리자 경로는 `scopes`에 `ADMIN`)와 `serviceToken`(헤더 `X-Internal-Service-Token`, order·coupon의 `/internal/v1/**`). 토큰 없이 여는 연산에는 `security`가 없습니다.
- 구매 흐름: `POST /api/v1/checkouts`(주문서 만들기, 201) → `PUT /api/v1/checkouts/{checkoutId}/coupon`(쿠폰 고르기) → `GET /api/v1/checkouts/{checkoutId}`(조회, `priceChanged`·`purchasable`) → `POST /api/v1/checkouts/{checkoutId}/orders`(결제하기: 주문 생성 + 결제 준비, 200, 본문에 `orderId`·`attemptId`·`amount`) → `POST /api/v1/orders/{orderId}/payments/confirm`. 주문서 id가 멱등키라 결제하기를 다시 보내면 같은 `orderId`를 돌려줍니다. 결제하기의 409는 `CHECKOUT_AMOUNT_MISMATCH`(`expectedAmount`가 주문서의 결제 금액과 다름)·`CHECKOUT_PRICE_CHANGED`(얼린 단가와 지금 가격이 다름)·`CHECKOUT_EXPIRED`(30분 지남)이고 모두 주문서를 다시 만들어 보여 준다는 뜻입니다. 쿠폰 거절 등 결제 준비 실패는 주문이 이미 만들어진 뒤라 응답 본문에 `orderId`가 있고 `POST /api/v1/orders/{orderId}/payments/prepare`로 쿠폰을 바꿔 다시 준비합니다. 옛 `POST /api/v1/orders`(장바구니로 바로 주문)는 없습니다.
- `202`는 두 곳입니다. 선착순 응모(`POST /api/v1/coupon-templates/{templateId}/entries`)는 접수만 했다는 뜻이고 `GET …/entries/me`로, 결제 승인(`POST /api/v1/orders/{orderId}/payments/confirm`)은 PG 결과 불명이고 `GET /api/v1/orders/{orderId}`로 결과를 조회합니다. 설명은 각 연산의 응답에 있습니다.
- 취소(`POST /api/v1/orders/{orderId}/cancel`)는 필수 헤더 `Idempotency-Key`(1~64자)로 고객의 취소 요청 하나를 구분합니다. 응답만 잃고 같은 키·같은 본문으로 다시 보내면 환불을 더 하지 않고 처음과 같은 환불액을 돌려주고, 같은 키에 다른 본문이면 409 `IDEMPOTENCY_KEY_REUSED`, 키가 없거나 길이가 틀리면 400 `BAD_REQUEST`입니다.
- 버전: 바깥 API는 `/api/v1/…`, 서비스 사이는 `/internal/v1/…`입니다. 표준 경로 `/.well-known/jwks.json`만 버전이 없습니다. [ADR 0007](../adr/0007-versioning.md)

## 오류 응답

서비스 6개가 같은 모양입니다. 본문은 `{"code": "…"}`이고 입력 검증 오류(400)에는 틀린 DTO 속성 이름 `field`가, 쿠폰 중복 발급(409)에는 `userCouponId`가 더해집니다. 메시지·스택·예외 이름은 싣지 않습니다. 연산마다 낼 수 있는 상태와 `code`가 응답 스키마의 `enum`으로 적혀 있어 계약에 없는 `code`나 속성이 나오면 시험이 실패합니다. 흔한 오류(400 검증, 401, 403, 500, DB 일시 장애 503)는 `components.responses`를 `$ref`로 씁니다.

Spring MVC의 표준 오류도 같은 모양입니다: 없는 경로 404 `NOT_FOUND`, 405 `METHOD_NOT_ALLOWED`, 415 `UNSUPPORTED_MEDIA_TYPE`, 깨진 JSON·타입이 틀린 값 400 `BAD_REQUEST`(display는 `INVALID_EXHIBITION`), 예기치 않은 오류 500 `INTERNAL_SERVER_ERROR`, DB 일시 장애 503 `SERVICE_UNAVAILABLE`(order·coupon·user·notification). 이 가운데 연산 밖 오류(없는 경로 404, 405, 415)는 연산마다 적지 않습니다. gateway가 직접 내는 오류(429·라우트 없음 404 등)는 이 모양이 아닙니다. 업무 오류 코드는 서비스마다 `ErrorType`에 있습니다. 결제 준비·승인·결제하기는 결제 결과를 HTTP 상태와 함께 `PaymentResponse`(`status`·`code`·`attemptId`·`amount`) 본문으로 돌려주는 경우가 있어, 그 연산의 오류 응답은 `anyOf`로 결제 결과와 오류 본문을 둘 다 적습니다(쿠폰 예약의 거절은 `UsageReply` 본문입니다). 규칙은 [예외와 오류 응답](../../.claude/rules/exception.md)입니다.

## 바꿀 때 순서

**동기 API**

1. `openapi/<서비스>.yaml`을 먼저 바꿉니다(경로·매개변수·본문 스키마·상태 코드·오류 `code`).
2. 컨트롤러·DTO를 계약대로 구현합니다.
3. `./gradlew :services:<서비스>:app:test`가 어긋난 곳을 알려 줍니다: 경로·메서드는 `RouteContractTest`, 응답·요청 모양은 API 시험의 `API 계약 위반` 실패.
4. 계약과 코드를 같이 커밋합니다.

계약이 틀렸다면 계약을 고칩니다. 시험이 아니라 코드가 의도한 계약과 다르면 코드를 고칩니다.

**메시지**

1. 스키마(`schemas/<토픽>/v1/`)와 필요하면 `asyncapi/<서비스>.yaml`을 먼저 바꿉니다. 채널은 보내는 서비스의 문서에 정의하고, 받는 서비스의 문서는 `$ref`로 가리킵니다.
2. fixture(`tests/support/.../contracts/<토픽>/v1/`)를 더하거나 고칩니다. 구 생산자의 모양은 `legacy/`에 둡니다.
3. 생산자·소비자 코드를 바꿉니다.
4. `./gradlew :tests:system:test --tests '*MessageSchemaContractTest*' --tests '*AsyncApiParityTest*'`와, 소비자가 모르는 필드를 읽는지 보는 서비스 시험 `./gradlew :services:<소비자 서비스>:app:test --tests '*ConsumerOpenModel*'`, 바꾼 모듈의 시험을 돌립니다.

## 시험이 막지 못하는 것

- API 시험이 부르지 않은 연산의 응답·오류 `code`: 계약과 코드가 같은지는 그 연산을 부르는 시험이 있을 때만 확인됩니다(경로·메서드는 `RouteContractTest`가 모두 봅니다).
- e2e와 gateway를 거치는 호출, 가짜 PG(`/dev/**`).
- 발행하는 메시지의 키와 헤더. 본문은 fixture로만 확인하고 생산자가 실제로 쓰는 값은 생산자 시험이 봅니다.
- `AsyncApiParityTest`의 발행 쪽은 소스의 `KafkaTemplate.send`·`ProducerRecord`·`DeadLetterPublishingRecoverer` 모양을 읽습니다. 다른 방식으로 보내는 코드를 더하면 이 시험이 못 읽을 수 있습니다.

## 하위 호환

- 선택 필드를 더하는 것은 괜찮습니다. 소비자는 모르는 필드를 무시하므로 메시지 스키마는 열린 모델입니다.
- 삭제, 이름·타입·의미 변경, 필수 필드 추가, enum 값 삭제는 같은 버전에서 하지 않습니다. 필요하면 `schemaVersion`을 올리고 `v2` 폴더를 새로 만들며 소비자 전환 순서를 먼저 정합니다.
- 모든 메시지 본문의 `schemaVersion`(지금 1, 스키마에서 `const: 1`·필수)이 계약 버전이고 폴더(`v1`)와 짝입니다. 헤더가 아니라 본문이라 DLT·outbox 행·로그에 남은 메시지도 스스로 버전을 말하고, 소비자는 지원하지 않거나 없는 값이면 DLT로 보냅니다. 상품 사건의 `version`은 색인 순서용이라 별개입니다. 토픽 이름에는 버전을 붙이지 않습니다([ADR 0007](../adr/0007-versioning.md)).
