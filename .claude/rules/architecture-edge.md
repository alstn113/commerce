---
paths:
  - "services/gateway/**"
  - "services/user/**"
  - "**/app/**/config/**"
  - "**/src/main/resources/*.yml"
  - "**/presentation/api/Internal*Controller.kt"
---

서비스마다 JWT를 검증합니다. gateway는 요청 제한과 경로 차단만 맡습니다.

# 인증·gateway·서버 분리

## 인증

| 규칙 | 검사 방법 |
|---|---|
| user가 `POST /api/v1/auth/tokens`에서 RS256 JWT를 발급합니다. 헤더 `kid` = 공개 키 지문, `sub` = 사용자 ID, `iss` = `user.token-issuer`, `roles` = `USER`·`ADMIN`, 만료는 `user.access-token-ttl`(기본 15분)입니다. refresh 토큰과 소셜 로그인은 없습니다. 로그인 실패는 이메일이 없어도 비밀번호가 틀려도 같은 401 `INVALID_CREDENTIALS`이고 없는 이메일도 BCrypt 비교를 한 번 거칩니다. 비밀번호는 공백만이면 안 되고 8자 이상, UTF-8 72바이트 이하(넘으면 400 `PASSWORD_TOO_LONG`)이며 가입·로그인이 같습니다. | `UserControllerApiTest`, `IssueAccessTokenServiceTest` |
| 서명 키 `user.signing-key`(PKCS#8 PEM)는 비면 기동에 실패합니다. 운영에서는 비밀 저장소에서 주입합니다. 기동 때 키를 만드는 `user.generate-signing-key=true`는 `test`·`local` 프로필 yml에서만 켭니다. 키 회전은 아직 없습니다. | `UserPropertiesTest`, `RsaSigningKeyTest` |
| order·coupon·notification은 Spring Security OAuth2 Resource Server로 검증합니다. 키는 user의 `/.well-known/jwks.json`(`jwk-set-uri`)에서 받고 `issuer-uri`로 `iss`를 대조하며, `AccessTokenClaimsValidator`가 `exp` 유무와 `sub`가 정규 표기의 양의 정수인지 확인해 아니면 401입니다. 컨트롤러는 `@CurrentUserId`(토큰 `sub`)로 사용자를 받고 `X-User-Id` 같은 헤더나 경로·본문의 사용자 ID를 믿지 않습니다(`/api/v1/users/me/...`). 분산 배포에서는 `jwk-set-uri`를 user의 내부 주소로 바꾸고 TLS(또는 mTLS) 위에서만 받습니다. | `AccessTokenClaimsApiTest`·`UserAccessTokenClaimsApiTest`(거절·수락), `UserTokenContractTest`(user 발급 토큰과 `TestJwt`의 모양), `OrderControllerApiTest`(위조 헤더·서명 변조), 배포 설정 리뷰 |
| `GET /api/v1/orders`(내 주문 목록)는 `@CurrentUserId`로 받은 토큰 소유자의 주문만 `before` 배타 커서(`id` 내림차순, `size` 기본 20·최대 50, 상태 필터 하나)로 돌려줍니다. 쿼리의 `userId`와 `X-User-Id`는 읽지 않고 모든 쿼리에 `user_id` 조건이 붙으며, 형식·범위 오류는 400 `INVALID_ORDER_LIST_QUERY`(작업명·사용자 ID·필드 이름만 INFO로 기록), 조회 SQL이 `commerce.order-list.query-timeout`(기본 1초, SQL 한 문장당)을 넘기면 503 `ORDER_LIST_TIMEOUT`입니다. 남의 주문은 목록에 나오지 않을 뿐 오류가 아니고(상세 `GET /api/v1/orders/{orderId}`는 404), gateway의 `/api/v1/orders/**` 라우트가 그대로 지나가며 별도 요청 제한은 없습니다. | `OrderListControllerApiTest`(위조 헤더·타 사용자 쿼리·만료 토큰·503·400 로그), `OrderListExplainIT`(두 SQL의 소유자 조건), `CommerceEndToEndTest` |
| 토큰 없이 받는 경로는 토스페이먼츠 웹훅 `POST /api/v1/webhooks/toss`, 개발용 `/dev/**`(컨트롤러 `DevController`와 이를 여는 별도 보안 설정 `DevSecurityConfig`가 모두 `@Profile("local", "test")`라 그 밖의 프로필은 `/dev` 허용 규칙이 없고 컨트롤러도 없어 인증이 필요하거나 404), `/actuator/health/**`, `/error`, 상품 조회(`GET /api/v1/products`·`/api/v1/products/*`), catalog의 `GET /api/v1/catalog/search`·`/api/v1/catalog/popular`, display의 `GET /api/v1/display/exhibitions/*`, user의 가입·로그인·JWKS뿐입니다. 웹훅에는 서명이 없으므로 본문을 믿지 않고, 우리 결제 시도가 없으면 PG를 부르지 않고 200을 주며 있으면 PG에 다시 조회해 반영합니다. | `DevControllerProfileTest`, `DevSecurityConfigTest`, `TossPaymentsWebhookControllerApiTest` |
| 쿠폰 `/internal/**`(order → coupon)과 order의 `/internal/**`(catalog → order)은 `X-Internal-Service-Token`을 `commerce.internal-service-token`과 `MessageDigest.isEqual`로 비교합니다. 없거나 틀리면 401이고(일반·관리자 JWT만 있으면 403) order·coupon·catalog는 값이 비면 기동에 실패합니다. notification에는 `/internal/**` 허용이 없습니다. gateway는 `/internal/**`·`/dev/**`·`/actuator/**`를 라우팅하지 않아 404이고, 경로 우회(`..`·`%`·`;`·`//`)는 400입니다. | `CouponControllerApiTest`, `InternalAuthorizationApiTest`, `InternalServicePropertiesTest`, `GatewayApiTest` |
| display는 order처럼 JWT를 검증합니다(`jwk-set-uri`·`issuer-uri`, `AccessTokenClaimsValidator`). `GET /api/v1/display/exhibitions/*`만 익명이고 `/api/v1/display/admin/**`는 `ADMIN`, 그 밖은 `/error`·`/actuator/health/**`·Prometheus 엔드포인트를 뺀 모두 거절(`denyAll`)입니다. display는 `/internal/**`을 열지 않고 order의 `/internal/v1/display/products`를 서비스 토큰으로 부릅니다. | `AdminExhibitionApiTest`, `ManagementPortTest` |
| catalog는 JWT를 검증하지 않습니다. `GET /api/v1/catalog/search`·`/api/v1/catalog/popular`만 익명으로 열고 `/internal/**`은 서비스 토큰, 그 밖은 모두 거절(익명은 401)입니다. 검색 커서는 서명 없는 base64url(`source|질의 해시|정렬 값|productId`)이고, 읽을 수 없거나 다른 질의의 커서, 서버가 정한 길(검색 또는 DB 폴백)과 `source`가 다른 커서는 400 `INVALID_CURSOR`입니다. DB 커서는 검색이 실제로 안 될 때만 받으므로 클라이언트가 order DB 부하를 강제할 수 없습니다. | `CatalogSecurityApiTest`, `SearchControllerApiTest`, `SearchProductsServiceTest`, `SearchApiIT` |
| order의 내부 읽기 API(catalog·display가 부름)는 `GET /internal/v1/products`(id 최대 100개)·`/internal/v1/products/scan`(전체 재색인)·`/internal/v1/products/search`(DB 폴백)·`/internal/v1/display/products`(display 전용: id 최대 100개, `{productId, name, price, status, purchasable, version}`, `purchasable` = 판매중 상품이고 판매중 SKU 재고 합 > 0, 없는 id는 생략, display 몫 세마포어만 DB 커넥션 전에 잡고 일반 조회 칸은 잡지 않음)·`/internal/v1/product-sales`(창·커서 집계)·`/internal/v1/product-sales/top`(측정용)입니다. 상품 항목의 `price`는 대표가, `stock`은 판매중 SKU 재고 합이고 `skus`는 싣지 않으며, 폴백 검색의 재고 조건은 판매중 SKU 최대 재고가 0보다 큰지(상품 id 역순으로 돌며 SKU의 UK 앞 컬럼으로 찾는 집계 스칼라 비교, `ProductSearchPlanIT`)입니다. 후보 선정과 재고 합 읽기는 한 `REPEATABLE_READ` 읽기 전용 트랜잭션(스냅샷)이라 같은 응답의 가격·재고·후보 조건이 한 시점의 값입니다(`ProductReadSnapshotIT`). DB를 지키려고 종류별 동시 실행 상한과 쿼리 기한이 있고(상품 읽기 쿼리와 판매중 SKU 재고 합 쿼리가 호출자를 따라 조회·전시 조회·공개 목록은 1초, 재색인 순회·DB 폴백 검색은 3초 — `ProductStockQueryTimeoutTest`, `SkuStockQueryTimeoutIT`) 넘으면 503(`PRODUCT_READ_BUSY`·`PRODUCT_SALES_BUSY`와 `*_TIMEOUT`)입니다. 풀이 차서 연결을 못 얻는 경우는 쿼리 기한 전에 실패하므로 `spring.datasource.hikari.connection-timeout`(3초)을 넘기면 상품 읽기(`ProductReadLimitHandler`)가 `PRODUCT_READ_TIMEOUT` 503으로 바꿉니다(`http_server_requests`의 503과 display의 `timeout`으로 셉니다). 값은 `commerce.product-read`(조회 6·순회 1·검색 3·전시 2, 판매 집계 몫과 합해 DB 풀보다 작지 않으면 기동 실패)와 `commerce.product-sales`(창 24시간·쪽 5,000주문·top 500 이하)입니다. | `InternalProductControllerApiTest`, `InternalDisplayProductApiTest`, `InternalProductLimitApiTest`(풀 포화 포함), `InternalProductSalesLimitApiTest`, `ProductReadPropertiesTest`, `OrderClientContractIT` |
| 인증 실패는 401 `UNAUTHORIZED`, 권한 부족은 403 `FORBIDDEN`입니다. 상품 등록·수정·삭제, SKU 등록·변경·삭제(`POST /api/v1/products/*/skus`, `PATCH·DELETE /api/v1/products/*/skus/*`)와 쿠폰 템플릿 생성(`POST /api/v1/coupon-templates`)은 `ADMIN`만 부릅니다(`authorities-claim-name: roles`, `authority-prefix: ROLE_`). SKU 경로는 `SecurityConfig`와 gateway의 `application.yml`에 개별 등록해야 합니다(빠지면 `anyRequest().authenticated()`가 일반 사용자를 통과시키고 gateway는 404). 관리자는 user DB의 `users.role`을 바꿔 만듭니다. 로컬에서만 user가 `local` 프로필로 뜰 때 `user.local-admin`(user의 `application-local.yml`, 이메일 `admin@commerce.local`, 비밀번호는 `USER_LOCAL_ADMIN_PASSWORD`, 기본값 `local-admin-1234`) 계정을 ADMIN으로 만들고, 이미 ADMIN이면 그대로 두며, 같은 이메일의 일반 사용자는 올리지 않고 경고만 남깁니다. 관리자를 만드는 공개 엔드포인트는 없습니다. | `ProductControllerApiTest`, `ProductSkuControllerApiTest`, `CouponControllerApiTest`, E2E(`CommerceEndToEndTest`의 앞문 SKU 경로), `EnsureAdminServiceTest`, `LocalAdminInitializerIT`(local 프로필), `LocalAdminInitializerProfileIT`(그 밖 프로필에는 빈이 없음) |
| 서비스끼리 모듈을 공유하지 않으므로 보안 설정·`CurrentUserId`·`UnauthorizedEntryPoint`는 서비스마다 둡니다. | `ArchitectureTest`의 서비스 경계 |

## 서버 분리와 내부 호출

| 결정 | 내용 |
|---|---|
| 배포 단위 | gateway, user, order, coupon, notification, catalog, display(role 분리 없음, 여러 대를 같은 jar로). order·coupon·catalog는 같은 jar를 api와 worker 두 벌로 띄웁니다. 결제·상품·장바구니·대사는 order에서 떼지 않습니다 |
| api·worker | 역할은 Spring 프로필로 고릅니다. 프로필을 안 주면 전부(로컬 기본), `api`는 컨트롤러만, `worker`는 스케줄러·Kafka 소비자만 뜹니다(예: `--spring.profiles.active=worker`, 로컬은 `local,worker`, ECS는 태스크 환경 변수 `SPRING_PROFILES_ACTIVE`). `@ApiOnly`는 `@Profile("api | !worker")`, `@WorkerOnly`는 `@Profile("worker | !api")`를 메타 애너테이션으로 달아서 둘을 함께 주면 둘 다 뜹니다. 프로필 이름은 오타가 나도 기동이 실패하지 않고 전부 뜹니다. `@Profile`이 겹치면 하나만 맞아도 뜨므로 `@ApiOnly`·`@WorkerOnly` 클래스에는 `@Profile`을 따로 달지 않고, local·test 전용인 `DevController`만 `@Profile("(local | test) & (api | !worker)")` 한 식을 씁니다. `ArchitectureTest`가 `@RestController`의 `@ApiOnly`(`DevController` 제외), `presentation/scheduler`·`consumer` 클래스의 `@WorkerOnly`, 그 클래스에 `@Profile`이 겹치지 않는지를 확인하고, 역할 테스트(`OrderRoleTest`·`CouponRoleTest`·`CatalogRoleTest`, `DevControllerProfileTest`)가 프로필별 빈 정의를 확인합니다. `commerce.jobs-enabled`·`coupon.jobs-enabled`는 역할과 별개로 스케줄러만 끄는 테스트용 스위치입니다. notification은 나누지 않습니다 |
| 나누는 기준 | 트래픽 모양이 달라 따로 늘려야 할 때, 한쪽이 죽어도 다른 쪽이 살아야 할 때, 보안 경계가 다를 때. 같은 트랜잭션·잠금으로 묶인 것은 나누지 않습니다 |
| 호출 방식 | 동기 내부 호출은 REST이고 쿠폰 `reserve` 하나입니다(동기 호출이 여러 갈래로 늘거나 내부 지연이 p99를 좌우하면 gRPC를 검토). 비동기는 Kafka이고 쿠폰 확정 계열은 Kafka 명령입니다 |
| gateway | Spring Cloud Gateway Server WebFlux(포트 8000, 버전은 [빌드 구성](architecture-build.md#빌드-구성-convention-plugin)). Redis 요청 제한이 WebFlux에만 내장이라 골랐습니다. 라우트는 gateway의 `application.yml`에 있는 바깥 API뿐이고(catalog는 GET `/api/v1/catalog/search`·`/api/v1/catalog/popular`만) 경로 우회는 `PathGuardFilter`가 400으로 막습니다. 업스트림은 서비스마다 `gateway.upstream.<서비스>` 주소 하나(`http://호스트:포트`, 기본은 로컬 포트, ECS에서는 Service Connect 이름 `http://order:8080` 등)로 가리키고 인스턴스 고르기와 실패한 인스턴스 피하기는 앞단이 맡습니다(앱에는 디스커버리·`lb://` 없음, [ADR 0009](../../docs/adr/0009-ecs-service-connect-for-internal-calls.md)). `Retry` 필터는 두지 않습니다(결제 승인 POST). 외부에는 gateway만 열고 서비스 포트는 사설 네트워크에 둡니다 |
| 요청 제한 | gateway는 클라이언트 주소를 키로 요청을 제한합니다. 키는 기본(`commerce.rate-limit.trusted-proxy-hops=0`)이 접속 주소이고, 신뢰하는 프록시 홉 수(ALB 노드 수가 아님)만큼 `X-Forwarded-For` 오른쪽에서 센 주소입니다. gateway 인입이 ALB뿐이고 ALB의 XFF 처리가 `append`(기본)인 단일 홉이면 1입니다. 0이면 ALB 뒤에서 접속 주소가 ALB 노드의 주소라 고객이 아니라 ALB 노드 주소별로 한도를 나눠 씁니다. 홉 수가 0이면 이 헤더를 읽지 않고 헤더가 없거나 여러 개면 접속 주소를 씁니다(`GatewayConfigTest`). 가입·로그인(`POST /api/v1/users`, `POST /api/v1/auth/tokens`)은 초당 2·버스트 10, 선착순 입장·대기열(`/api/v1/coupon-templates/*/entries/**`·`queue/**`)과 상품 읽기·catalog 검색·인기·전시 조회(`GET /api/v1/display/exhibitions/*`)는 초당 20·버스트 40이며 넘으면 429입니다(`commerce.rate-limit.*`, 전시는 `commerce.rate-limit.display.replenish-rate`·`burst-capacity`). Redis가 죽거나 멈추면(타임아웃 200ms) 제한 없이 통과합니다. 주소 단위의 거친 제한은 운영에서 ALB에 붙인 AWS WAF 속도 기반 규칙이 맡고, 이 제한기는 WAF가 없는 로컬·시험과 경로별 세밀한 한도를 맡습니다. 쿠폰의 서버별 상한(`LocalRateLimitConfig`)은 그대로 둡니다 |
| 경로 버전 | 바깥 API는 `/api/v1/…`, 서비스 사이 호출은 `/internal/v1/…`입니다. gateway는 접두를 벗기지 않고 서비스도 같은 전체 경로를 매핑하므로(OpenAPI 스냅샷이 서비스별로 같은 경로를 냄) 컨트롤러·`SecurityConfig`·gateway의 `application.yml`·내부 클라이언트가 모두 전체 경로를 씁니다. 버전을 붙이지 않는 것은 표준 경로인 `/.well-known/jwks.json`, 개발용 `/dev/**`, 운영 도구 `/actuator/**`·`/v3/api-docs`입니다. `/internal/**` 보안 규칙은 접두 `/internal/`로 걸므로 버전과 무관합니다. 올리는 절차는 [ADR 0007](../../docs/adr/0007-versioning.md)입니다 |
| 인증 | 서비스마다 JWT를 검증하고 gateway는 검증하지 않습니다. `Authorization`과 서비스 토큰은 그대로 전달됩니다 |
| 한계 | 토큰 발급을 직접 구현했습니다(운영이라면 IdP나 Spring Authorization Server). refresh 토큰·로그아웃·키 회전은 없습니다 |

### 알려진 한계

| 한계 | 지금 처리 |
|---|---|
| 신뢰 프록시 수(`trusted-proxy-hops`)를 실제 프록시 수와 다르게 주면 키가 틀립니다(크게 주면 클라이언트가 보낸 앞쪽 값을 읽어 위조로 제한을 피하고, 작게 주면 프록시 주소로 뭉침) | 값은 배포 설정이 정하며 앱이 검증하지 않습니다. 로컬·단일 호스트는 0입니다 |
| gateway는 서비스마다 주소 하나만 알아서 인스턴스를 직접 고르지 않고 죽은 인스턴스를 거르지 않습니다. 로컬에서 같은 서비스를 여러 대 띄워도 gateway는 한 대만 봅니다 | 운영은 Service Connect 프록시(라운드 로빈, 실패 인스턴스 회피, 연결 재시도 2회)가 맡습니다([05](../../docs/architecture/05-deployment-aws.md), 동작은 배포해 보지 않음). 로컬 다중 인스턴스는 앞에 프록시를 두거나 서비스 직접 호출로 확인합니다 |
| Redis 장애 중 제한 요청마다 ERROR 로그와 스택이 남고, 장애 테스트는 연결 거부만 봅니다 | 로그를 알림 신호로 쓰거나 레벨을 조정합니다. 응답이 멈추는 경우는 직접 확인했습니다(요청당 약 250ms 지연 뒤 통과) |
| 서비스 포트가 바깥에 열리면 gateway의 요청 제한·경로 차단을 건너뜁니다 | 서비스의 JWT·관리자·내부 토큰 검사는 그대로입니다. 배포에서 gateway만 공개합니다 |
| 공개 웹훅 `POST /api/v1/webhooks/toss`에는 요청 제한이 없고 시도마다 PG 조회가 일어납니다 | 서명이 없다는 기존 결정을 따릅니다. 필요하면 전용 제한을 둡니다 |
| gateway에 요청 본문 상한·읽기 기한이 없습니다 | 외부 LB가 맡는다고 봅니다 |
| 역할 테스트는 빈 정의만 만들고(`DefinitionOnlyContext`) E2E는 전부 뜨는 서버와 `api` 프로필 서버(order 둘째)만 씁니다 | worker 빈을 api 빈이 주입하는 오류와 api·worker를 따로 띄운 흐름은 자동 검증하지 않습니다 |
| 역할 프로필 이름은 검사하지 않습니다(`wroker` 같은 오타는 기동 실패가 아니라 전부 뜸) | 태스크 정의 리뷰로 `api`·`worker` 철자를 확인합니다. 값이 틀리면 api 태스크에 스케줄러가 뜰 수 있습니다 |
| 서비스 토큰 하나를 서비스들이 공유합니다 | 토큰이 새면 `/internal/**`이 뚫리고 서비스별 구분·키 회전이 없습니다 |
| 서비스 전용 설정 키가 `commerce.` 접두사를 공유하고 스케줄러 스위치 `jobs-enabled`는 `commerce.`·`coupon.`·`notification.`로 갈립니다 | 키가 yml·테스트·로드테스트 스크립트에 흩어져 있어 옮길 때는 `order.*`·`gateway.*`로 나누고 키마다 바인딩을 테스트로 확인합니다 |
| 랭킹 Redis와 쿠폰 Redis가 같은 인스턴스인지는 앱이 검사하지 않습니다 | 용도별 인스턴스 분리와 `maxmemory-policy`는 배포 설정(ElastiCache 파라미터 그룹)과 메모리·퇴출 알림이 지킵니다 |
