---
paths:
  - "gateway/**"
  - "user/**"
  - "**/app/**/config/**"
  - "**/src/main/resources/*.yml"
  - "**/presentation/api/Internal*Controller.kt"
---

인증은 서비스마다 JWT를 검증하고, gateway는 요청 제한과 경로 차단만 맡습니다.

# 인증·gateway·서버 분리

## 인증

| 규칙 | 검사 방법 |
|---|---|
| user가 `POST /auth/tokens`에서 RS256 JWT를 발급합니다. 헤더 `kid` = 공개 키 지문, `sub` = 사용자 ID, `iss` = `user.token-issuer`, `roles` = 사용자 역할(`USER`·`ADMIN`), 만료는 `user.access-token-ttl`(기본 15분)입니다. refresh 토큰과 소셜 로그인은 없습니다. 로그인 실패는 이메일이 없어도 비밀번호가 틀려도 같은 401 `INVALID_CREDENTIALS`이고, 없는 이메일도 BCrypt 비교를 한 번 거칩니다. 비밀번호 정책은 가입·로그인이 같습니다(공백만은 안 됨, 8자 이상, UTF-8 72바이트 이하, 넘으면 400 `PASSWORD_TOO_LONG`). | `UserControllerApiTest`, `IssueAccessTokenServiceTest` |
| 서명 키는 `user.signing-key`(PKCS#8 PEM, 운영은 비밀 저장소에서 주입)로 받습니다. 비어 있으면 기동에 실패합니다. 기동 때 키를 만드는 `user.generate-signing-key=true`는 `test`·`local` 프로필 yml에서만 켭니다(재기동하면 이전 토큰이 모두 무효가 되고 인스턴스마다 키가 달라짐). 키 회전(옛 공개 키를 함께 공개하는 기간)은 아직 없습니다. | `UserPropertiesTest`, `RsaSigningKeyTest` |
| order·coupon·notification은 Spring Security OAuth2 Resource Server로 토큰을 검증합니다. 키는 user의 `/.well-known/jwks.json`(`jwk-set-uri`)에서 받고 `issuer-uri`로 `iss`를 대조합니다. 네 서비스 모두 `AccessTokenClaimsValidator`로 `exp`가 있는지, `sub`가 정규 표기의 양의 정수인지 확인하고 아니면 401입니다. 컨트롤러는 `@CurrentUserId`(토큰 `sub`)로 사용자를 받고 `X-User-Id` 같은 헤더나 경로·본문의 사용자 ID를 믿지 않습니다(`/users/me/...`). | `AccessTokenClaimsApiTest`(만료·exp 없음·sub 없음·음수·0·문자·다른 발급자), `OrderControllerApiTest`(위조 헤더·서명 변조) |
| 분산 배포에서는 각 서비스의 `jwk-set-uri`를 user의 내부 서비스 주소로 바꿉니다(기본값 `localhost:8083`은 단일 호스트 실습용). 공개 키를 받는 연결은 TLS(또는 서비스 메시 mTLS)를 전제로 하고, 평문 HTTP로 다른 호스트의 JWKS를 받지 않습니다. | 배포 설정 리뷰 |
| 토큰 없이 받는 경로는 토스페이먼츠 웹훅 `POST /webhooks/toss`, 개발용 `/dev/**`, `/actuator/health/**`, `/error`, 상품 조회(`GET /products`·`/products/*`), catalog의 `GET /catalog/search`·`/catalog/popular`와 user의 가입·로그인·JWKS뿐입니다. `/dev/**`의 `DevController`는 `@Profile("local", "test")`라 운영 프로필에는 빈이 없어 404입니다. 웹훅에는 토스페이먼츠 서명이 없으므로 본문을 믿지 않습니다. 우리 결제 시도가 없으면 PG를 부르지 않고 200을 주고, 있으면 PG에 다시 조회해 반영합니다. | `DevControllerProfileTest`, `TossPaymentsWebhookControllerApiTest` |
| 쿠폰 `/internal/**`(order → coupon)과 order의 `/internal/**`(catalog → order)은 `X-Internal-Service-Token` 헤더를 `commerce.internal-service-token`과 `MessageDigest.isEqual`로 비교합니다. 없거나 틀리면 401이고(서비스 토큰 없이 부른 일반·관리자 JWT는 403), order·coupon·catalog 모두 값이 비면 기동에 실패하며 테스트·로컬 값은 프로필 yml에 둡니다(`InternalServiceAuthorizationManager`는 서비스마다 둡니다). notification에는 `/internal/**` 허용이 없습니다. Kafka의 쿠폰 명령·결과와 `product-events`는 같은 토큰으로 HMAC 서명해 이 보호를 이어 갑니다. gateway는 `/internal/**`·`/dev/**`·`/actuator/**`를 라우팅하지 않아 404이고, 경로 우회(`..`·`%`·`;`·`//`가 든 경로)는 400으로 막습니다. | `CouponControllerApiTest`, `InternalAuthorizationApiTest`, `InternalServicePropertiesTest`, `GatewayEndToEndTest` |
| catalog는 JWT를 검증하지 않습니다. `GET /catalog/search`·`/catalog/popular`만 익명으로 열고(다른 메서드는 거절) `/internal/**`은 서비스 토큰, 그 밖은 모두 거절(익명은 401)입니다. 검색 커서는 서비스 토큰에서 파생한 키로 서명해 변조하거나 다른 질의에 쓴 커서를 400 `INVALID_CURSOR`로 거절합니다. | `CatalogSecurityApiTest`, `SearchControllerApiTest` |
| order의 내부 읽기 API(catalog가 부름)는 `GET /internal/products`(id 최대 100개)·`/internal/products/scan`(전체 재색인)·`/internal/products/search`(DB 폴백)·`/internal/product-sales`(창·커서 집계)·`/internal/product-sales/top`(측정용, catalog 코드는 부르지 않음)입니다. DB를 지키려고 종류별 동시 실행 상한과 쿼리 기한이 있고 넘으면 503(`PRODUCT_READ_BUSY`·`PRODUCT_SALES_BUSY`와 `*_TIMEOUT`)입니다. `commerce.product-read`는 조회 6·순회 1·검색 3(합이 DB 풀 크기보다 작지 않으면 기동 실패, 조회 쿼리 1초·나머지 3초), `commerce.product-sales`는 창 24시간 이하·쪽 5,000주문 이하·top 500 이하·쪽 2·top 1·쿼리 10초입니다. | `InternalProductControllerApiTest`, `InternalProductLimitApiTest`, `InternalProductSalesLimitApiTest`, `ProductReadPropertiesTest`, `OrderClientContractIT` |
| 인증 실패는 401 `UNAUTHORIZED`, 권한 부족은 403 `FORBIDDEN`입니다. 상품 등록·수정·삭제(`POST /products`, `PATCH`·`DELETE /products/*`)와 쿠폰 템플릿 생성(`POST /coupon-templates`)은 `ADMIN`만 부릅니다(`authorities-claim-name: roles`, `authority-prefix: ROLE_`). 관리자는 API로 만들지 않고 user DB의 `users.role`을 바꿔 만듭니다. | `ProductControllerApiTest`, `CouponControllerApiTest`, E2E |
| 사용자 ID는 user DB가 새로 발급합니다. **기존 주문·쿠폰·알림 데이터가 없는 전제입니다.** 운영 이관 때는 기존 소유자 ID를 검증된 계정에 먼저 매핑하고, 신규 ID는 그보다 큰 값에서 시작하게 `AUTO_INCREMENT`를 올린 뒤 가입을 엽니다. | 이관 절차 리뷰 |
| 서비스끼리 모듈을 공유하지 않으므로 보안 설정·`CurrentUserId`·`UnauthorizedEntryPoint`는 서비스마다 둡니다. | `ArchitectureTest`의 서비스 경계 |

## 서버 분리와 내부 호출

| 결정 | 내용 |
|---|---|
| 배포 단위 | gateway, user, order, coupon, notification, catalog. order·coupon·catalog는 같은 jar를 api와 worker 두 벌로 띄웁니다. 결제·상품·장바구니·대사는 order에서 떼지 않습니다 |
| api·worker | `commerce.role`이 `all`(기본, 속성이 없으면 전부)·`api`(컨트롤러만)·`worker`(스케줄러·Kafka 소비자만)를 고릅니다. 예: `java -jar order-service.jar --commerce.role=worker`. 서비스 `app/config/`의 `@ApiOnly`·`@WorkerOnly`가 `RoleCondition`을 걸고, 값이 틀리면(`wroker`) 기동에 실패합니다. `ArchitectureTest`는 `@RestController`가 `@ApiOnly`를, `presentation/scheduler`·`presentation/consumer` 클래스가 `@WorkerOnly`를 달았는지 확인하고, 역할 테스트(`OrderRoleTest`·`CouponRoleTest`·`CatalogRoleTest`)가 스케줄링을 켜는 설정까지 포함해 역할별 빈 정의를 확인합니다. 기존 `commerce.jobs-enabled`·`coupon.jobs-enabled`는 역할과 별개로 스케줄러만 끄는 스위치(테스트용)입니다. worker도 웹 서버는 떠 있고 컨트롤러가 없어 404입니다. notification은 나누지 않습니다 |
| 나누는 기준 | 트래픽 모양이 달라 따로 늘려야 할 때, 한쪽이 죽어도 다른 쪽이 살아야 할 때, 보안 경계가 다를 때. 같은 트랜잭션·잠금으로 묶인 것은 나누지 않습니다 |
| 동기 내부 호출 | REST(HTTP + JSON)를 씁니다. gRPC는 동기 호출이 여러 갈래로 늘거나 부채꼴 호출이 생기거나 내부 호출 지연이 p99를 좌우할 때 바꿉니다. 바깥 API는 REST로 둡니다 |
| 비동기 | Kafka. 쿠폰 확정 계열은 Kafka 명령으로 옮겼고 동기 내부 호출은 `reserve` 하나입니다 |
| gateway | Spring Cloud Gateway Server WebFlux(포트 8000, 버전은 [빌드 type](architecture-build.md#빌드-type)). Redis 요청 제한(`RequestRateLimiter`)이 WebFlux에만 내장이라 이 유형을 골랐습니다. 라우트는 `gateway.yml`의 바깥 API뿐이고(catalog는 GET `/catalog/search`·`/catalog/popular` 두 경로뿐이라 그 밖의 `/catalog/**`는 404) 경로 우회는 `PathGuardFilter`가 400으로 막습니다. 업스트림은 `spring.cloud.discovery.client.simple.instances.<서비스>[n].uri`와 `lb://`로 가리키고 order는 라운드 로빈입니다. Gateway `Retry` 필터를 두지 않습니다(결제 승인 POST). 외부에는 gateway만 열고 서비스 포트는 사설 네트워크에 둡니다 |
| 요청 제한 | gateway가 맡습니다. 접속 주소 키로 가입·로그인(`POST /users`, `POST /auth/tokens`)은 초당 2·버스트 10, 선착순 입장·대기열(`/coupon-templates/*/entries/**`, `/coupon-templates/*/queue/**`)은 초당 20·버스트 40이고 넘으면 429입니다. 상품 읽기(`GET /products`·`/products/*`)와 catalog 검색·인기도 초당 20·버스트 40입니다. 값은 `commerce.rate-limit.account.*`·`first-come.*`·`catalog.*`로 바꿉니다. Redis가 죽거나 멈추면 제한 없이 통과합니다(요청을 막지 않음, Redis 타임아웃 200ms). `X-Forwarded-For`는 믿지 않습니다. 쿠폰의 서버별 상한(`LocalRateLimitConfig`)은 그대로 둡니다 |
| 인증 | 서비스마다 JWT를 검증하고 gateway는 검증하지 않습니다. gateway는 `Authorization`을 그대로 전달하고, 쿠폰 `/internal/**`의 서비스 토큰도 그대로입니다 |
| 한계 | 토큰 발급을 직접 구현했습니다. 운영이라면 IdP나 Spring Authorization Server를 씁니다. refresh 토큰·로그아웃·키 회전은 없습니다 |

### 서버 분리의 알려진 한계

| 한계 | 지금 처리 |
|---|---|
| 제한 키가 접속 주소라 LB·프록시 뒤에서는 모든 클라이언트가 한 키로 뭉칩니다 | LB가 `X-Forwarded-For`를 붙이는 환경이면 신뢰할 프록시를 정해 `KeyResolver`를 바꿔야 합니다. 로컬·단일 호스트에서는 그대로 동작합니다 |
| order 인스턴스 목록이 정적이고 헬스 체크가 없습니다 | 죽은 인스턴스도 설정에서 빼기 전까지 라운드 로빈 몫을 받습니다. 운영 디스커버리나 LB 헬스 체크는 후속입니다 |
| Redis 장애 중 제한 요청마다 ERROR 로그와 스택이 남고 장애 테스트는 연결 거부만 봅니다 | 로그는 알림 신호로 쓰거나 레벨을 조정합니다. 응답이 멈춘 경우는 직접 확인했고(요청당 약 250ms 지연 뒤 통과) 자동 테스트는 없습니다 |
| gateway가 `/.well-known/jwks.json`을 바깥에 공개합니다 | 공개 키라 의도한 것입니다. 보호가 필요하면 따로 정합니다 |
| `PathGuardFilter`는 `[\w~-]`와 이름 중간의 `.`만 허용합니다 | 경로에 인코딩 문자나 `;`가 필요해지면 정규식을 넓힙니다 |
| 역할 테스트는 빈 정의만 만들고 인스턴스를 만들지 않습니다(`DefinitionOnlyContext`). E2E는 `all`로만 뜹니다 | worker 빈을 api 빈이 주입하는 오류와 api·worker를 따로 띄운 흐름은 자동 검증하지 않습니다. 표식이 붙은 빈을 다른 main 코드가 참조하지 않는 것은 확인했습니다 |
| 서비스 포트가 바깥에 열리면 gateway의 요청 제한·경로 차단을 건너뜁니다 | 서비스의 JWT·관리자·내부 토큰 검사는 그대로 적용됩니다. 배포에서 gateway만 공개합니다 |
| 공개 웹훅 `POST /webhooks/toss`에는 요청 제한이 없고 시도마다 PG 조회가 일어납니다 | 서명이 없다는 기존 결정을 따릅니다. 필요하면 웹훅 전용 제한을 따로 둡니다 |
| gateway에 요청 본문 상한·읽기 기한을 두지 않았습니다 | 외부 LB가 맡는다고 봅니다 |
| 제한 키가 IPv6는 주소 단위이고 가입과 로그인은 한 버킷을 나눠 쓰며 제한 응답에 `X-RateLimit-*` 헤더가 실립니다 | 프리픽스 집계와 라우트 분리는 필요할 때 정하고 헤더 값은 비밀이 아닙니다 |
| 제한 라우트는 YAML 순서로 범용 라우트보다 앞에 둡니다(`GatewayRoutesTest`가 순서를 확인) | 경로마다 429를 확인하는 E2E는 일부 경로만 있습니다 |
| `commerce.role`이 빈 값이면 `all`로 풀립니다(틀린 값은 기동 실패) | 두 역할을 모두 켜는 쪽이라 데이터가 틀어지지는 않습니다 |
| 서비스 전용 설정 키가 `commerce.`를 공유합니다. order의 `commerce.coupon-base-url`·`commerce.pay-limit`·`commerce.jobs-enabled` 등과 gateway의 `commerce.rate-limit.*`가 서비스 공통 키(`commerce.role`, `commerce.internal-service-token`)와 같은 접두사를 쓰고, 스케줄러 스위치 `jobs-enabled`는 `commerce.`·`coupon.`·`notification.`로 갈립니다 | 키가 yml·테스트·로드테스트 스크립트에 흩어져 있고 하나라도 놓치면 조용히 기본값으로 돌아가 이번 이름 변경에서는 옮기지 않았습니다. 옮길 때는 `order.*`·`gateway.*`로 나누고 키마다 값이 바인딩되는지 테스트로 확인합니다 |
| 관리자 API(`POST`·`PATCH`·`DELETE /products`, `POST /coupon-templates`)의 익명·일반 사용자 거부는 서비스 테스트가 확인하고 gateway 경유 E2E는 관리자 성공만 봅니다 | 권한 판정은 서비스에만 있습니다 |
| 서비스 토큰 하나를 서비스들이 공유하고 Kafka 서명도 같은 키입니다 | 토큰이 새거나 한 서비스가 뚫리면 `/internal/**`(쿠폰 사용, order 내부 읽기)과 서명이 모두 뚫리고 서비스별 구분·키 회전이 없습니다 |
| 랭킹 Redis가 쿠폰 Redis와 같은 인스턴스인지는 설정한 접속 대상(host·port, `localhost`·`127.0.0.1` 동일시)으로만 비교해 같은 IP를 가리키는 다른 호스트명은 못 잡습니다 | 배포 설정 리뷰에서 봅니다 |
| 토큰을 바꾸거나 서명 도입 전에 받은 검색 커서는 400 `INVALID_CURSOR`입니다 | 첫 쪽부터 다시 받습니다 |

## 이름 변경의 알려진 한계

| 한계 | 지금 처리 |
|---|---|
| 주문·gateway의 설정 파일 이름이 `application.yml`에서 `<서비스>.yml`(`spring.config.name`)로 바뀌었습니다. `./config/application.yml`을 쓰던 배포는 그 파일을 읽지 못합니다 | 이 저장소는 배포 설정을 추적하지 않고 coupon·notification·user는 이미 같은 방식입니다. 외부 설정 파일 이름을 `<서비스>.yml`로 바꿔 배포합니다 |
| Kafka DLT 레코드의 예외 헤더(`kafka_dlt-exception-*`)와 로거 이름은 패키지 이름을 담아 루트 패키지 변경으로 값이 바뀌었습니다(`…notification.Dlt`는 `…notification.DeadLetter`가 됨) | 진단용이고 읽는 소비자가 없습니다. 저장소 밖의 로그 검색·알림 규칙은 새 이름으로 고쳐야 합니다 |
| `reconciliation_items.ours`는 `InternalPayment.toString()`을 저장하므로 이름 변경 전 행은 `OurPayment(`, 이후 행은 `InternalPayment(`로 시작합니다. 대사 로그의 `ours=`도 `internal=`로 바뀌었습니다 | 사람이 읽는 진단 값이고 읽어서 해석하는 코드가 없습니다. 열 이름은 적용된 마이그레이션이라 유지합니다 |
| 선착순 Redis 키 접두 `fc:`는 약어지만 문자열 키이고, 진행 중인 행사의 대기 순번·입장권이 배포 중 끊기지 않게 유지합니다 | 바꾸려면 진행 중인 행사가 없을 때 키를 옮깁니다 |
