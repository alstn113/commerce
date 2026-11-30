# API 계약

서비스 사이의 계약 원본입니다. 동기 HTTP API(서비스 6개)와 Kafka 메시지(토픽 5개와 DLT)를 탭 둘로 봅니다.

```bash
cd <저장소 루트>
python3 -m http.server 4001 -d docs
```

`http://localhost:4001/contracts/`를 엽니다. 주소 끝에 `?view=asyncapi`를 붙이면 AsyncAPI 탭이, `?view=openapi&svc=coupon`이면 그 서비스의 OpenAPI가 열립니다. OpenAPI와 AsyncAPI 모두 Redoc(CDN 고정 버전, 인터넷 필요)으로 그리는 읽기 전용 화면입니다. 요청을 직접 보내 보려면 gateway에 `curl`이나 `.http` 파일을 씁니다. `file://`로 열면 뷰어 대신 이 실행 안내만 뜹니다.

## 무엇이 원본인가

| 계약 | 원본 | 지키는 시험 |
|---|---|---|
| 동기 HTTP API | **서비스 코드**(Controller·DTO). `openapi/<서비스>.yaml`은 코드에서 뽑아 커밋한 스냅샷입니다 | `<서비스>/app`의 `OpenApiSnapshotIT`: 서비스 앱을 띄워 `/v3/api-docs`를 받아 스냅샷과 비교하고, 다르면 실패합니다 |
| Kafka 메시지 | **손으로 쓴** `asyncapi.yaml`(토픽·키·발행/소비 서비스와 그룹)과 `schemas/<토픽>/v1/*.schema.json`(JSON Schema draft-07) | `MessageSchemaContractTest`: fixture(`tests/support/src/main/resources/contracts/<토픽>/v1/`, `legacy/` 포함)를 스키마로 검증하고 토픽 주소를 코드 상수와 대조합니다. 소비자 서비스(`order`·`coupon`·`notification`·`catalog`)의 `ConsumerOpenModelIT`: 소비자가 모르는 필드를 무시하는지 확인합니다 |

스냅샷에는 서비스 이름(`info.title`)과 버전(`info.version`)만 넣고 서버 주소는 넣지 않습니다(환경마다 다르기 때문). 상태 코드·오류 응답은 코드에서 읽히는 만큼만 적히므로 부족하면 컨트롤러에 `@ApiResponse`를 더합니다.

## 서비스별 공개 범위

OpenAPI 스냅샷의 서비스 6개가 어떻게 열려 있는지입니다(gateway는 문서 대상이 아님). 규칙의 원문은 [인증·gateway·서버 분리](../../.claude/rules/architecture-edge.md)입니다.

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
- 버전: 바깥 API는 `/api/v1/…`, 서비스 사이는 `/internal/v1/…`입니다. 표준 경로 `/.well-known/jwks.json`만 버전이 없습니다. [ADR 0007](../adr/0007-versioning.md)

## 오류 응답

서비스 6개가 같은 모양입니다. 본문은 `{"code": "…"}`이고 입력 검증 오류(400)에는 틀린 DTO 속성 이름 `field`가, 쿠폰 중복 발급(409)에는 `userCouponId`가 더해집니다. 메시지·스택·예외 이름은 싣지 않습니다. Spring MVC의 표준 오류도 같은 모양입니다: 없는 경로 404 `NOT_FOUND`, 405 `METHOD_NOT_ALLOWED`, 415 `UNSUPPORTED_MEDIA_TYPE`, 깨진 JSON·타입이 틀린 값 400 `BAD_REQUEST`(display는 `INVALID_EXHIBITION`), 예기치 않은 오류 500 `INTERNAL_SERVER_ERROR`, DB 일시 장애 503 `SERVICE_UNAVAILABLE`(order·coupon·user·notification). 업무 오류 코드는 서비스마다 `ErrorType`에 있고 OpenAPI 스냅샷에는 오류 응답이 없습니다. gateway가 직접 내는 오류(429·라우트 없음 404 등)는 이 모양이 아닙니다. 규칙은 [예외와 오류 응답](../../.claude/rules/exception.md)입니다.

## 바꿀 때 순서

**동기 API**

1. 코드를 바꿉니다.
2. `./gradlew :services:<서비스>:app:test --tests '*OpenApiSnapshotIT*'`가 스냅샷과 다르다고 실패합니다.
3. 의도한 변경이면 `./gradlew :services:<서비스>:app:test --tests '*OpenApiSnapshotIT*' -Popenapi.update=true`로 `openapi/<서비스>.yaml`을 새로 쓰고, diff를 리뷰해서 코드와 함께 커밋합니다.

**메시지**

1. 스키마(`schemas/<토픽>/v1/`)와 필요하면 `asyncapi.yaml`을 먼저 바꿉니다.
2. fixture(`contracts/<토픽>/v1/`)를 더하거나 고칩니다. 구 생산자의 모양은 `legacy/`에 둡니다.
3. 생산자·소비자 코드를 바꿉니다.
4. `./gradlew :tests:system:test --tests '*MessageSchemaContractTest*' --tests '*ConsumerOpenModelIT*'`와 바꾼 모듈의 시험을 돌립니다.

## 하위 호환

- 선택 필드를 더하는 것은 괜찮습니다. 소비자는 모르는 필드를 무시하므로 스키마는 열린 모델입니다.
- 삭제, 이름·타입·의미 변경, 필수 필드 추가, enum 값 삭제는 같은 버전에서 하지 않습니다. 필요하면 `schemaVersion`을 올리고 `v2` 폴더를 새로 만들며 소비자 전환 순서를 먼저 정합니다.
- 모든 메시지 본문의 `schemaVersion`(지금 1, 스키마에서 `const: 1`·필수)이 계약 버전이고 폴더(`v1`)와 짝입니다. 헤더가 아니라 본문이라 DLT·outbox 행·로그에 남은 메시지도 스스로 버전을 말하고, 소비자는 지원하지 않거나 없는 값이면 DLT로 보냅니다. 상품 사건의 `version`은 색인 순서용이라 별개입니다. 토픽 이름에는 버전을 붙이지 않습니다([ADR 0007](../adr/0007-versioning.md)).

## `/v3/api-docs` 노출

- 운영: `springdoc.api-docs.enabled=false`라서 엔드포인트가 없습니다. `local` 프로필(`application-local.yml`)과 시험 프로필에서만 켭니다.
- 켜도 익명으로는 못 받습니다. order·coupon·notification·user는 유효한 JWT, catalog는 서비스 토큰(`X-Internal-Service-Token`), display는 `ADMIN` JWT가 필요합니다. 공개 경로는 늘리지 않았습니다.
- gateway는 `/v3/**`를 라우팅하지 않고 gateway 자신은 문서 대상이 아닙니다.
- 지키는 시험: `ApiDocsExposureTest`(서비스 6개의 기본 yml은 끄고 local yml만 켬), 각 서비스의 `OpenApiSnapshotIT`(익명 401)와 notification의 `OpenApiDisabledIT`(운영 설정으로 끄면 인증해도 404).
