같이 성공해야 하는 작업은 한 트랜잭션에서 직접 호출하고, 외부 호출과 재시도의 경계는 흐름마다 명시합니다.

# 아키텍처

## 서비스와 모듈

| 서비스 | 맡는 일 | 현재 영속성 |
|---|---|---|
| order | 상품·장바구니·주문, 결제·취소·대사, 쿠폰 명령과 주문 사건 릴레이 | MySQL `order_db`는 JPA + Querydsl을 사용합니다. 조건부 상태 전이는 Querydsl 벌크 갱신, 선점(`FOR UPDATE SKIP LOCKED`)·`INSERT IGNORE`는 네이티브 쿼리입니다. |
| coupon | 쿠폰 발급·사용, 명령 기록, 선착순 응모·대기열 | MySQL `coupon_db`는 JPA + Querydsl을 사용합니다. 선착순 판정은 Redis Lua로 처리합니다. |
| notification | 주문 사건 수신, 알림 발송·재시도 | MySQL `notification_db`는 JPA + Querydsl을 사용합니다. |
| user | 가입·로그인, 액세스 토큰(JWT) 발급, 공개 키(JWKS) 제공 | MySQL `user_db`는 JPA를 사용합니다. 비밀번호는 BCrypt 해시만 저장합니다. |
| gateway | 바깥 API 라우팅, 가입·로그인·선착순 입장의 요청 제한 | DB가 없습니다. 제한 카운터만 Redis에 둡니다. |

| 규칙 | 검사 방법 |
|---|---|
| 서비스는 각자의 DB를 소유합니다. 다른 서비스와는 HTTP·Kafka로 통신합니다. `system-test`에서 네 서비스를 조립하고, gateway는 bootJar를 별도 프로세스로 띄웁니다(E2E). | Gradle 모듈 설정 검토, 통합 테스트 |
| gateway는 `app` 모듈 하나입니다. core·infra·도메인이 없고 서비스 모듈을 의존하지 않습니다. 계층·서비스 경계 검사는 네 서비스에만 걸리고 gateway 소스는 코드 작성 규칙을 받습니다. WebFlux라 서비스의 webmvc와 클래스패스를 섞지 않습니다. | `CodeRuleTest`, E2E |
| 설정 파일은 서비스마다 `<서비스>.yml`·`<서비스>-<프로필>.yml`이고 진입점이 `spring.config.name`을 지정합니다(`system-test`가 네 서비스를 한 클래스패스에 올려 `application.yml`이 섞이지 않게 함). | 기동 실패, `OrderRoleTest`, `GatewayEndToEndTest` |
| `core`는 domain·application을 담습니다. domain은 Kotlin·Java와 자기 서비스의 domain에만 의존합니다. application은 domain·application과 Spring의 stereotype·transaction·dao, SLF4J를 사용합니다. | Gradle 컴파일, `LayerRuleTest` |
| `infra`는 자기 서비스의 `core`에 의존합니다. `app`은 자기 서비스의 `core`·`infra`를 조립합니다. presentation과 infra 사이의 직접 참조는 금지합니다. | Gradle 컴파일, `LayerRuleTest` |
| 모듈이 막는 것: `core`의 프레임워크 의존(JPA·Jackson·Kafka·Redis·웹), `app`의 영속성·Redis 라이브러리 의존, `infra`의 웹 의존(`spring-web`이 딸려 오는 `order:infra`·`user:infra`는 MVC·서블릿만 막힙니다). 나머지는 `ArchitectureTest`·`LayerRuleTest`가 막습니다. | Gradle 컴파일, `ArchitectureTest`, `LayerRuleTest` |
| 폴더와 타입의 배치는 [DTO·폴더 배치표](dto.md)를 따릅니다. | `LayerRuleTest`의 모듈·계층 검사, 세부 배치는 리뷰 |
| 입력 포트를 두지 않습니다. HTTP·스케줄러·Kafka 진입점은 구체 Service를 호출합니다. 입력 포트(`UseCase` 인터페이스)를 두지 않는 것은 의도입니다. 구현이 하나뿐인 인터페이스를 서비스마다 늘리지 않기 위함입니다. application 포트 인터페이스는 저장소·PG·메시지 발행 등 나가는 경계에만 둡니다. 예외로, 서비스 안 도메인 순환을 끊을 때는 아래 도메인의 `application/port/`에 포트를 두고 위 도메인의 Handler가 구현합니다(의존 역전, 예: order의 `UnpaidAttemptReleasePort`를 payment의 `AttemptReleaseHandler`가 구현). 도메인 방향은 reconciliation → cancel → payment → ordering → outbox이고, 공유 타입은 common에 두며 common은 다른 도메인을 의존하지 않습니다(`ArchitectureTest`의 「서비스 안 도메인 방향」이 common과 order 방향을 검사합니다). 외부 클라이언트 등 어댑터 내부 인터페이스의 필요성은 리뷰에서 판단합니다. | 리뷰. 포트 위치는 `LayerRuleTest`가 계층으로 확인합니다. |
| Service 하나는 유스케이스 하나를 맡고 공개 진입점은 `operator fun invoke` 하나입니다. Service·Handler에 다른 Service를 주입하는 대신 공유 조율을 Handler에 둡니다. | 현재 `LayerRuleTest`는 정규식으로 일부 선언과 import·정규명 참조를 검사합니다. `operator`와 선언 형태는 `CodeRuleTest`에 검사를 더해 보강합니다. |

`LayerRuleTest`는 읽은 계층이 비어 있거나 해소된 예외가 허용 목록에 남아 있으면 실패합니다. 기존 위반 허용 목록은 줄여 갑니다. 구문 검사로 확인하기 어려운 실제 타입 의존까지 자동 검사할 필요가 생기면 컴파일 결과를 검사하는 도구 도입을 리뷰에서 판단합니다.

### 빌드 type

모듈 구성은 [LINE build-recipe-plugin](https://github.com/line/gradle-multi-project-support)으로 합니다. `settings.gradle.kts`는 `include(":order:core")`를 한 줄에 하나 쓰고, 각 모듈의 `gradle.properties`에 `type=`을 둡니다. 루트 `build.gradle.kts`가 `configureByTypePrefix("kotlin")`과 `configureByTypeHaving("조각")`으로 의존성과 플러그인을 붙입니다(type을 `-`로 나눈 조각). 의존성 좌표는 모두 `gradle/libs.versions.toml`에 두고, 빌드 스크립트에 `"group:artifact"` 문자열을 쓰지 않습니다(`CodeRuleTest`).

| 조각 | 붙는 것 |
|---|---|
| `kotlin` | Kotlin·JDK 25, Boot BOM, Spotless, kotlin-reflect, Kotest·MockK |
| `core` | spring-context·tx, SLF4J |
| `infra` | 자기 `core`, jackson-module-kotlin |
| `app` | Boot 플러그인, 자기 `core`·`infra`, webmvc, jackson-module-kotlin, `<서비스>-service.jar` |
| `jpa` | data-jpa(JDBC 포함), Flyway(+MySQL 드라이버), Querydsl(KSP), JPA·allopen 플러그인. DB가 없는 모듈에는 붙이지 않습니다. |
| `gateway` | Boot 플러그인, Spring Cloud BOM(`2025.1.5`, Boot 4.0·4.1 지원 열차), Gateway Server WebFlux·LoadBalancer 스타터, reactive Redis, `gateway-service.jar`. `app`과 달리 core·infra를 붙이지 않습니다. |
| `jdbc` `kafka` `redis` `resilience` `security` `validation` `restclient` | 각 스타터(Resilience4j, OAuth2 리소스 서버) |
| `opensearch` | opensearch-java(Apache HttpClient 5 전송, Jackson 3 매퍼) |
| `caffeine` | Caffeine(Boot BOM이 버전을 정함) |
| `systemtest` | 네 서비스 전체와 Testcontainers·ArchUnit, `e2eTest` 작업(gateway bootJar에 의존) |

| 모듈 | type |
|---|---|
| `*:core` | `kotlin-core` |
| `order:infra` | `kotlin-infra-jpa-kafka-resilience-restclient` |
| `coupon:infra` | `kotlin-infra-jpa-kafka-redis` |
| `notification:infra` | `kotlin-infra-jpa-resilience` |
| `user:infra` | `kotlin-infra-jpa-security` |
| `order:app` | `kotlin-app-jdbc-kafka-security-validation` |
| `coupon:app`, `notification:app` | `kotlin-app-kafka-security` |
| `user:app` | `kotlin-app-security-validation` |
| `catalog:infra` | `kotlin-infra-kafka-redis-resilience-restclient-opensearch-caffeine` |
| `catalog:app` | `kotlin-app-kafka-security-validation` |
| `gateway:app` | `kotlin-gateway` |
| `system-test` | `kotlin-systemtest` |

조각은 그 모듈이 컴파일에 쓰는 것만 붙입니다. app이 런타임에만 필요한 Flyway·Redis·Resilience4j는 infra에서 따라옵니다. `./gradlew allProjectReport`로 모듈마다 붙은 조각을 봅니다.

## 인증

| 규칙 | 검사 방법 |
|---|---|
| user가 `POST /auth/tokens`에서 RS256 JWT를 발급합니다. 헤더 `kid` = 공개 키 지문, `sub` = 사용자 ID, `iss` = `user.token-issuer`, `roles` = 사용자 역할(`USER`·`ADMIN`), 만료는 `user.access-token-ttl`(기본 15분)입니다. refresh 토큰과 소셜 로그인은 없습니다. 로그인 실패는 이메일이 없어도 비밀번호가 틀려도 같은 401 `INVALID_CREDENTIALS`이고, 없는 이메일도 BCrypt 비교를 한 번 거칩니다. 비밀번호 정책은 가입·로그인이 같습니다(공백만은 안 됨, 8자 이상, UTF-8 72바이트 이하, 넘으면 400 `PASSWORD_TOO_LONG`). | `UserControllerApiTest`, `IssueAccessTokenServiceTest` |
| 서명 키는 `user.signing-key`(PKCS#8 PEM, 운영은 비밀 저장소에서 주입)로 받습니다. 비어 있으면 기동에 실패합니다. 기동 때 키를 만드는 `user.generate-signing-key=true`는 `test`·`local` 프로필 yml에서만 켭니다(재기동하면 이전 토큰이 모두 무효가 되고 인스턴스마다 키가 달라짐). 키 회전(옛 공개 키를 함께 공개하는 기간)은 아직 없습니다. | `UserPropertiesTest`, `RsaSigningKeyTest` |
| order·coupon·notification은 Spring Security OAuth2 Resource Server로 토큰을 검증합니다. 키는 user의 `/.well-known/jwks.json`(`jwk-set-uri`)에서 받고 `issuer-uri`로 `iss`를 대조합니다. 네 서비스 모두 `AccessTokenClaimsValidator`로 `exp`가 있는지, `sub`가 정규 표기의 양의 정수인지 확인하고 아니면 401입니다. 컨트롤러는 `@CurrentUserId`(토큰 `sub`)로 사용자를 받고 `X-User-Id` 같은 헤더나 경로·본문의 사용자 ID를 믿지 않습니다(`/users/me/...`). | `AccessTokenClaimsApiTest`(만료·exp 없음·sub 없음·음수·0·문자·다른 발급자), `OrderControllerApiTest`(위조 헤더·서명 변조) |
| 분산 배포에서는 각 서비스의 `jwk-set-uri`를 user의 내부 서비스 주소로 바꿉니다(기본값 `localhost:8083`은 단일 호스트 실습용). 공개 키를 받는 연결은 TLS(또는 서비스 메시 mTLS)를 전제로 하고, 평문 HTTP로 다른 호스트의 JWKS를 받지 않습니다. | 배포 설정 리뷰 |
| 토큰 없이 받는 경로는 토스페이먼츠 웹훅 `POST /webhooks/toss`, 개발용 `/dev/**`, `/actuator/health/**`, `/error`와 user의 가입·로그인·JWKS뿐입니다. `/dev/**`의 `DevController`는 `@Profile("local", "test")`라 운영 프로필에는 빈이 없어 404입니다. 웹훅에는 토스페이먼츠 서명이 없으므로 본문을 믿지 않습니다. 우리 결제 시도가 없으면 PG를 부르지 않고 200을 주고, 있으면 PG에 다시 조회해 반영합니다. | `DevControllerProfileTest`, `TossPaymentsWebhookControllerApiTest` |
| 쿠폰 `/internal/**`(order → coupon)은 `X-Internal-Service-Token` 헤더를 `commerce.internal-service-token`과 `MessageDigest.isEqual`로 비교합니다. 없거나 틀리면 401입니다. order·coupon 모두 값이 비면 기동에 실패하고, 테스트·로컬 값은 프로필 yml에 둡니다. order도 `/internal/**`을 같은 방식으로 보호하고(`InternalServiceAuthorizationManager`는 서비스마다 둡니다), 서비스 토큰 없이 부른 일반·관리자 JWT는 403입니다. notification에는 `/internal/**` 허용이 없습니다. Kafka의 쿠폰 명령·결과는 같은 토큰으로 HMAC 서명해 이 보호를 이어 갑니다. gateway는 `/internal/**`·`/dev/**`·`/actuator/**`를 라우팅하지 않아 404이고, 경로 우회(`..`·`%`·`;`·`//`가 든 경로)는 400으로 막습니다. | `CouponControllerApiTest`, `InternalAuthorizationApiTest`, `InternalServicePropertiesTest`, `GatewayEndToEndTest` |
| 인증 실패는 401 `UNAUTHORIZED`, 권한 부족은 403 `FORBIDDEN`입니다. 상품 등록(`POST /products`)과 쿠폰 템플릿 생성(`POST /coupon-templates`)은 `ADMIN`만 부릅니다(`authorities-claim-name: roles`, `authority-prefix: ROLE_`). 관리자는 API로 만들지 않고 user DB의 `users.role`을 바꿔 만듭니다. | `ProductControllerApiTest`, `CouponControllerApiTest`, E2E |
| 사용자 ID는 user DB가 새로 발급합니다. **기존 주문·쿠폰·알림 데이터가 없는 전제입니다.** 운영 이관 때는 기존 소유자 ID를 검증된 계정에 먼저 매핑하고, 신규 ID는 그보다 큰 값에서 시작하게 `AUTO_INCREMENT`를 올린 뒤 가입을 엽니다. | 이관 절차 리뷰 |
| 서비스끼리 모듈을 공유하지 않으므로 보안 설정·`CurrentUserId`·`UnauthorizedEntryPoint`는 서비스마다 둡니다. | `ArchitectureTest`의 서비스 경계 |

## 현재 전송 계약

| 흐름 | 전달과 복구 | 검사 방법 |
|---|---|---|
| 쿠폰 사용 | `reserve`는 동기 HTTP입니다. `confirm`·`release`·`restore`는 주문 상태 변경과 같은 트랜잭션에서 outbox에 기록하고, 릴레이가 `orderId`를 키로 `coupon-usage-commands`에 서명해 발행합니다. 쿠폰은 같은 명령을 멱등으로 처리하고 `coupon-usage-results`로 결과를 돌려주며, 주문은 결과를 outbox 행에 조건부로 반영합니다. 결과가 오지 않으면 기한이 지나 같은 `commandId`로 재발행하고, 확정 전에 온 `restore`는 쿠폰이 `RETRY`를 돌려줘 주문이 백오프 뒤 다시 보냅니다. 확정이 최종 거절(422급)되면 주문을 보류하고 승인 취소 흐름으로 넘깁니다. 절차는 [쿠폰 명령의 Kafka 전환](#쿠폰-명령의-kafka-전환)입니다. | `RelayCouponCommandsServiceIT`, `CouponCommandDeliveryIT`, `CouponReplyListenerIT`, `UsageCommandListenerIT`, `CancelHeldOrdersServiceIT` |
| 주문 사건 | 주문 상태와 직렬화한 사건을 함께 커밋합니다. 릴레이는 주문별 앞 사건이 발행되기를 기다리고, `orderId`를 키로 `order-events`에 발행합니다. 알림은 `eventId`로 중복을 제거하고(36자를 넘는 ID와 40자를 넘는 사건 종류는 잘려 저장되지 않게 소비 경계에서 거절해 DLT로 보냅니다) inbox와 알림을 함께 커밋한 뒤 ack합니다. 발행 성공 후 완료 기록에 실패하면 원래 사건을 재전송합니다. | `RelayOrderEventsServiceIT`, `OrderEventListenerIT` |
| 선착순 발급 | 202는 DB 접수 완료를 뜻합니다. 접수 뒤 `templateId`를 키로 `coupon-issue-requests`에 발행을 시도합니다. 발행에 실패하거나 발급 결과가 없으면 배치가 접수 행을 다시 발행합니다. Redis 당첨 뒤 DB 기록에 실패하면 같은 사용자의 재요청이 접수를 이어받습니다. 소비자는 템플릿·사용자 조합으로 중복 발급을 막고 처리 커밋 뒤 ack합니다. | `EnterFirstComeServiceTest`, `FirstComeCouponIT` |
| Kafka 소비 실패 | 모든 토픽(`order-events`, `coupon-issue-requests`, `coupon-usage-commands`, `coupon-usage-results`)에서 일시 장애는 재시도하고, 읽을 수 없는 메시지는 각 토픽의 DLT로 보냅니다. 소비 서비스가 원인을 확인하고 재처리합니다. 재처리 식별자와 호환성은 [메시지 계약](dto.md#메시지-계약)을 따릅니다. | 소비자 통합 테스트, 리뷰 |

### 쿠폰 명령의 Kafka 전환

`reserve`만 동기 HTTP로 남고 `confirm`·`release`·`restore`는 Kafka 명령으로 보냅니다. 결과는 쿠폰이 결과 사건으로 돌려주고 주문이 outbox 행에 반영합니다. 전송 보장은 「순서」가 아니라 「쿠폰 쪽 멱등 처리와 선행 상태 검사」, 그리고 「주문 쪽 조건부 종료」에 둡니다. 구현은 order의 `KafkaCouponCommandPublisher`·`RelayCouponCommandsService`·`ReceiveCouponReplyService`·`CouponReplyListener`, coupon의 `UsageCommandListener`·`KafkaUsageResultPublisher`이고 토픽·그룹 이름은 `UsageKafkaConfig`와 `UsageTopicContractTest`가 대조합니다.

| 결정 | 내용 |
|---|---|
| 왜 reserve는 남기나 | 사용자가 결제 준비에서 결과를 기다리고, 실패하면 곧바로 사용자에게 답해야 합니다. 서킷 브레이커 `coupon`은 `reserve`에만 남고, 릴레이는 쿠폰이 아니라 Kafka 발행을 부릅니다(발행 타임아웃 3초, 실패는 outbox 재시도) |
| 토픽 | `coupon-usage-commands`(order 발행 → coupon 소비, 그룹 `coupon-usage`), `coupon-usage-results`(coupon 발행 → order 소비, 그룹 `order-coupon-results`). 둘 다 파티션 3, 키는 `orderId`, 실패한 소비는 각 토픽의 `.DLT`로 갑니다. 주 토픽은 발행하는 쪽이, DLT는 소비하는 쪽이 선언합니다(coupon은 시작 순서 때문에 명령 토픽도 같은 설정으로 선언합니다) |
| 순서 | 발행 순서를 믿지 않습니다. 릴레이는 앞 명령을 기다리지 않고 재시도로도 순서가 뒤집히므로 키(`orderId`)는 같은 주문을 한 소비 스레드가 차례로 처리해 잠금 경합을 줄이는 용도입니다. 정확성은 수신 측 선행 상태 검사가 맡습니다. 확정 전에 `restore`가 오면(`RESERVED`) 쿠폰은 상태를 바꾸지 않고 `CONFIRM_PENDING`을 결과로 돌려주고, 주문이 백오프 뒤 같은 명령을 다시 보냅니다. 소비자는 선행 명령을 기다리며 파티션을 막지 않습니다 |
| 중복·재전송 | 명령 ID는 outbox 행 id(`commandId`)이고 업무 중복 제거는 기존 쿠폰 명령 기록의 (`usageId`, 순번)와 요청 해시입니다. 같은 명령을 다시 받으면 쿠폰은 상태를 바꾸지 않고 저장된 결과를 다시 발행합니다. 같은 순번에 다른 본문이면 `IDEMPOTENCY_MISMATCH`입니다. 소비 커밋 직후 ack 전에 죽어 다시 받아도 같습니다. HTTP 컨트롤러가 호출 바깥에서 하던 중복 키 재시도(`retryOnDuplicateKey`)는 소비자에서는 예외를 던져 컨테이너 재시도가 대신합니다 |
| 명령 메시지 `coupon-usage-commands` | `commandId`, `type`(`CONFIRM`·`RELEASE`·`RESTORE`), `orderId`, `usageId`, `data`. `data`는 확정 `{discountAmount}`, 해제 `{reason}`, 복원 `{cancelCompletedAt, fault}`입니다. 순번은 `type`이 정합니다. 발행은 outbox에 저장한 값 그대로이고 재발행해도 `commandId`가 같습니다. 저장된 outbox 본문(`payload`, `seq` 포함)의 형식은 바꾸지 않습니다 |
| 결과 메시지 `coupon-usage-results` | `commandId`, `orderId`, `usageId`, `type`, `kind`, `outcome`, `compensationCouponId`·`expiresAt`(복원 보상일 때만). `kind`는 주문이 다음 행동을 고르는 분류입니다: `DONE`(처리됨), `RETRY`(선행 상태가 아직 없음), `BAD_REQUEST`·`NOT_FOUND`·`CONFLICT`·`UNPROCESSABLE`(최종 거절, 지금 HTTP 400·404·409·422와 같은 뜻). `outcome`은 쿠폰의 `UsageOutcome` 이름이고 주문은 `RESTORE`의 `DONE`에서 복원 결과(`RESTORED`·`NOT_RESTORED`·`COMPENSATED`)로 씁니다. 쿠폰이 `UsageOutcome`을 `kind`로 분류하는 표가 `httpStatusOf`와 어긋나지 않는지 모든 `UsageOutcome`에 대해 테스트합니다 |
| 결과 검증 | 주문은 결과를 행에 반영하기 전에 소비 경계에서 검증합니다: `kind`·`type`이 알려진 값이고, `RESTORE`의 `DONE`은 `outcome`이 `RESTORED`·`NOT_RESTORED`·`COMPENSATED`·`RELEASED`(확정이 거절된 사용 건의 복원은 해제로 끝남) 중 하나이며, `COMPENSATED`는 보상 쿠폰 id와 읽을 수 있는 만료 시각이 있어야 합니다. 어기면 행을 닫지 않고 DLT로 보냅니다(`DONE`인데 보상 사건이 빠지는 일을 막음). 행의 `command`와 결과의 `type`이 다르면 결과를 버립니다 |
| 버전 | 기존 `order-events`처럼 JSON에 버전 필드를 두지 않고 fixture 디렉터리로 고정합니다(`contracts/coupon-usage-commands/v1/`, `contracts/coupon-usage-results/v1/`). 선택 필드 추가는 호환 변경이고 필수 필드 추가·삭제·의미 변경은 새 버전과 소비자 전환 순서를 먼저 정합니다. 받는 쪽은 모르는 필드를 무시합니다 |
| 서명 | `/internal/**`의 서비스 토큰(`commerce.internal-service-token`) 보호를 Kafka에서도 이어 갑니다. 발행하는 쪽이 `토픽\n키\n본문`에 HMAC-SHA256(키는 서비스 토큰)을 구해 레코드 헤더 `x-internal-signature`에 16진수로 싣고, 받는 쪽이 같은 값을 다시 구해 `MessageDigest.isEqual`로 비교합니다(명령은 order가 서명하고 coupon이 검증, 결과는 반대). 헤더가 없거나 틀리면 재시도 없이 DLT로 보내고 업무 상태를 바꾸지 않습니다. 토큰 값이 비면 기동에 실패하는 기존 규칙이 그대로 적용됩니다. 토픽 ACL은 이와 별개로 두는 것이 좋지만 이 보호의 전제가 아닙니다 |
| 주문 쪽 행 전이 | 릴레이: `PENDING` → 집어서 `SENDING`(임대 30초, 새 토큰) → 발행 성공하면 같은 토큰으로 임대 기한을 「결과 기한」(`max(30초, 백오프)`, 백오프는 1·2·4…최대 60초)으로 늘리고 시도 +1. 발행 실패는 같은 토큰으로 `PENDING`(시도 +1, 백오프). 릴레이의 모든 갱신은 `SENDING`이고 자기 토큰일 때만 먹힙니다(이미 닫혔거나 다른 작업자가 집었으면 아무것도 바꾸지 않음). 결과: 최종 결과(`DONE`·최종 거절)는 행이 `SENDING` 또는 `PENDING`이면 토큰과 무관하게 조건부 갱신으로 닫습니다(릴레이가 타임아웃으로 `PENDING`으로 돌려놓은 뒤 진짜 결과가 와도 반영). 닫힌 행(`DONE`·`FAILED`)은 다시 열지 않습니다. `RETRY`는 `SENDING`일 때만 `PENDING`(백오프)으로 돌립니다(늦게 온 옛 `RETRY`는 최종 결과를 막지 못함). 행을 닫는 갱신에 성공한 한 트랜잭션만 후속 처리를 하고 커밋 뒤 ack합니다 |
| 후속 처리 | HTTP 때와 같습니다: 해제 완료 → 시도 `CLOSED`, 복원 완료 → 주문 쿠폰 결과와 `COUPON_COMPENSATED` 사건(보상일 때), 확정이 `UNPROCESSABLE`이면 주문을 보류하고 승인 취소 흐름으로, 해제 최종 거절은 시도를 `MANUAL_REVIEW`로, 그 밖의 최종 거절은 행을 `FAILED`로 닫고 `ALERT` 로그 |
| 주문 상태 | 주문은 쿠폰 결과를 기다리지 않습니다. 결제 승인(`PAID`)·취소는 지금처럼 outbox 기록과 같은 트랜잭션에서 끝나고, 결과 사건은 outbox 행과 위 후속 처리만 바꿉니다 |
| 커밋·ack 순서 | 쿠폰: 쿠폰 DB 커밋 → 결과 발행 확인 → 명령 ack. 결과 발행이 실패하면 ack하지 않고 같은 명령을 다시 받아 저장된 결과를 재생합니다. 주문: 주문 DB 커밋 → 결과 ack. DLT 발행이 실패하면 원본 offset을 넘기지 않습니다(Spring Kafka `DefaultErrorHandler` 기본) |
| 결과 사건 유실 | 결과가 중간에서 사라지면 주문의 결과 기한이 지나 같은 `commandId`로 재발행하고, 쿠폰이 저장된 결과를 다시 보냅니다 |
| 쿠폰 서비스 다운 | 명령은 토픽에 쌓이고(보존 기간 안), 주문은 기한마다 같은 명령을 다시 발행하므로 중복이 행마다 최대 60초에 한 건씩 쌓입니다. 복구하면 첫 건이 상태를 바꾸고 나머지는 저장된 결과를 재생합니다 |
| 실패·DLT | 쿠폰·주문 소비자 모두 일시 장애는 0.5초 시작·2배·최대 30초 간격으로 재시도합니다. 기존 오류 처리기는 재시도 횟수·시간 상한이 없어(기존 토픽과 같은 관례) 계속 실패하는 레코드는 그 파티션을 막고, 읽을 수 없는 메시지·알 수 없는 `type`·필수 필드 누락·서명 오류·결과 검증 실패는 재시도 없이 DLT로 갑니다. 명령이 DLT로 가면 결과가 없으므로 주문 행은 기한마다 재발행을 반복하고 시도가 10번째부터 `ALERT` 로그를 남깁니다(HTTP 때와 같은 방식). 결과에 맞는 행이 없거나 이미 닫혔으면 로그만 남기고 ack합니다. 재처리는 사람이 원인을 확인한 뒤 합니다 |
| 기존 HTTP 엔드포인트와 배포 순서 | 쿠폰의 `/internal/usages/*/confirm`·`release`·`restore`와 Service는 이번 변경에서 지우지 않습니다. 소비자가 같은 Service를 부르고, 롤링 배포 중 옛 주문과 새 쿠폰이 함께 있거나 주문을 되돌릴 때 필요합니다. 주문 쪽 HTTP 전송 코드(`CouponAdapter.send`, `CouponReply.NotSent`)는 지웁니다. 배포는 쿠폰(소비자 추가, HTTP 유지) → 주문 순서이고, outbox 스키마와 저장된 본문을 바꾸지 않아 롤백은 주문을 이전 버전으로 되돌리면 됩니다. 새 주문과 옛 주문이 같은 행을 번갈아 집어도 쿠폰 명령은 멱등이고 행 종료는 조건부라 한 번만 반영됩니다. 제거 조건은 모든 주문 인스턴스가 새 버전이고 옛 방식으로 보내던 `SENDING` 행이 없는 것이며, 다음 단계에서 세 엔드포인트와 요청 DTO를 지웁니다 |
| 실행 역할 | 쿠폰의 명령 소비자와 주문의 결과 소비자는 `@WorkerOnly`입니다 |

알려진 한계:

| 한계 | 지금 처리 |
|---|---|
| 쿠폰 명령 기록은 종료 30일 뒤 정리됩니다. 그 뒤에는 옛 명령을 다시 받아도 저장된 결과를 재생하지 못합니다(HTTP 때와 같음) | 주문이 결과를 30일 안에 반영한다고 봅니다. 쿠폰이 30일 넘게 죽어 있으면 사람이 대조합니다 |
| 확정 명령이 계속 DLT로 가면 주문은 `PAID`·쿠폰은 `RESERVED`에 남고 이후 취소의 복원이 `CONFIRM_PENDING`을 반복합니다 | 시도 10회째부터 `ALERT` 로그. `outbox`의 오래된 `PENDING`·`SENDING` 행이 대조 대상입니다. 자동 대조 작업은 없습니다 |
| 영구 오류 명령은 기한마다 DLT 기록을 새로 만듭니다 | 재발행을 멈추는 상한은 두지 않습니다. 사람이 행을 닫거나 원인을 고칩니다 |
| 오래 막힌 행이 배치 한도를 먼저 차지해 새 행 발행이 늦을 수 있습니다 | 한 번에 20건을 집고 가득 차면 이어서 집습니다 |
| `commandId`는 DB 자동 증가 값이라 DB 스냅샷을 되돌리면 재사용될 수 있습니다 | 결과는 `usageId`·`orderId`·`type`도 같아야 반영합니다 |
| 결과 반영은 소비 폴링만큼 늦습니다 | 확정은 원래 비동기입니다 |
| 서명은 서비스 토큰 하나를 양쪽이 공유합니다 | 토큰이 새면 `/internal/**`과 같이 뚫립니다. 키 회전은 없습니다 |
| 결과가 릴레이의 「결과 기한」 기록보다 먼저 반영되는 드문 경쟁에서는 그 발행의 시도 횟수가 집계되지 않습니다. 빠른 `RETRY`가 이기면 `attempts`가 오르지 않아 10회째 `ALERT`도 나오지 않을 수 있습니다 | 행은 정상적으로 닫힙니다. `RETRY`가 계속되는 행은 오래된 `PENDING` 행과 `last_result`로 대조합니다 |
| `ALERT` 로그 문구가 「결과 대기」와 「복원이 확정을 기다림」을 구분하지 않습니다 | 사유는 `last_result`와 쿠폰 쪽 결과로 확인합니다 |
| DLT로 보낸 레코드 뒤에 같은 파티션의 정상 레코드가 없으면 오프셋이 커밋되지 않아 재기동 때 DLT가 한 번 더 쌓일 수 있습니다 | 기존 두 서비스와 같은 오류 처리기 관례입니다 |
| 주문 서버가 여러 대일 때 어느 서버가 어느 결과 파티션을 받는지는 E2E가 단언하지 않습니다 | 결과 반영은 DB 조건부 갱신이라 서버가 달라도 같습니다 |
| 쿠폰의 DB 지연 중 중복 처리 같은 동시성은 쿠폰 쪽 잠금과 명령 기록에 맡기고 이 단계에서 따로 재현하지 않았습니다 | 기존 쿠폰 IT가 확인합니다 |
| 결과 토픽 발행이 영구히 실패하면 쿠폰 명령 소비 파티션이 멈춥니다(쿠폰 DB는 이미 커밋된 뒤이고, 오류 처리기에 재시도 상한을 두지 않은 결정의 결과입니다) | 결과 발행·DB 장애는 복구되면 같은 명령을 다시 받아 저장된 결과를 재생하며 풀립니다. 소비 지연으로 감지합니다 |
| 릴레이가 한 번에 20건에 같은 30초 임대를 주므로 배치 뒤쪽 행은 첫 발행 전에 임대가 끝나 다른 작업자가 같은 `commandId`를 중복 발행할 수 있습니다 | 쿠폰이 `commandId`와 (`usageId`, 순번)·요청 해시로 멱등 처리해 결과는 같습니다 |
| 서명된 결과의 `kind`와 `outcome` 조합 모순은 검증하지 않고, 숫자 enum 값도 Jackson 기본 설정대로 허용합니다 | 서명한 생산자는 쿠폰 서비스 코드뿐이고 `kind`는 `UsageOutcome`에서 계산합니다 |
| 같은 서비스 토큰을 쓰는 API·워커 쌍 가운데 한쪽 토큰만 다르게 배포하면 기동 때 잡지 못하고 서명 오류 DLT 증가로 드러납니다 | 빈 값만 기동에서 막습니다. DLT 건수와 미결 `outbox` 행으로 감지합니다 |
| 메시지 키가 본문 `orderId`와 같은지 소비자가 검사하지 않습니다 | 서명이 토픽·키·본문을 함께 덮고 생산자는 우리 코드뿐입니다. 키는 처리 순서 용도라 어긋나도 정확성은 쿠폰 쪽 멱등·선행 상태 검사가 지킵니다 |
| 구·신 바이너리를 함께 띄운 롤백은 실행해 확인하지 않았습니다 | `outbox` 스키마·저장 본문이 같고 명령이 멱등이며 행 종료가 조건부라 가능하다고 봅니다 |

## 트랜잭션과 영속성

| 규칙 | 검사 방법 |
|---|---|
| 단일 DB 작업은 Spring 프록시를 거쳐 호출되는 `@Transactional` 진입점에서 시작합니다. 같은 객체 안에서 메서드를 직접 호출해도 프록시 경계가 생기지 않습니다. | 리뷰, 롤백 통합 테스트 |
| 중간 커밋이 필요한 결제 승인·릴레이는 `TransactionTemplate`으로 의도 기록 또는 임대 → 외부 호출 → 결과 기록을 나눕니다. 외부 호출은 DB 트랜잭션 사이에서 실행합니다. 기본 `REQUIRED`는 바깥 트랜잭션에 참여하므로 흐름 전체를 감싸면 중간 커밋이 사라집니다. 흐름마다 경계 소유자, 전파, 격리 수준 전제, 롤백·재시도 단위를 명시합니다. | PG 호출 전 의도 커밋, 발송 중 DB 작업 종료, 결과 기록 실패 후 재시도를 통합 테스트로 확인합니다. |
| Handler는 호출자의 트랜잭션에 참여하는지 직접 여는지 선언합니다. `OrderExpiryHandler`·`AttemptReleaseHandler`는 호출자 경계에 참여합니다. `PaymentResultHandler`는 결과 반영에 `TransactionTemplate`을 사용합니다. | 리뷰, 롤백 통합 테스트 |
| PG 취소는 명시적 예외입니다. 먼저 취소 의도를 커밋합니다. 다음 트랜잭션에서 주문 행을 다시 잠그고 PG 호출과 결과 반영을 직렬화합니다. `PgCancelHandler`는 최초에 저장한 키·금액·사유로 보내며 최초 전송 시각에서 14일을 넘기면 재전송을 중단합니다. 잠금 밖으로 옮기려면 결제별 진행 상태와 복구 경로를 먼저 마련하고 동시 부분 취소와 PG 성공 후 DB 커밋 실패를 검증합니다. | `CancelOrderServiceIT`, 변경 시 해당 실패 경로의 실DB 테스트와 리뷰 |
| JPA 어댑터의 클래스 단위 `@Transactional`은 메서드 전체에 적용되고 기본 전파로 호출자의 트랜잭션에 참여합니다. 어댑터 밖으로 나온 무결성 예외를 호출자가 잡아도 이미 rollback-only일 수 있습니다. 같은 트랜잭션에서 다시 쓰면 커밋 때 `UnexpectedRollbackException`이 날 수 있습니다. 중복 키 경합은 원자적으로 처리하거나 실패한 경계가 롤백된 뒤 새 트랜잭션에서 재시도합니다. 쿠폰 HTTP의 현행 재시도는 Service 호출 바깥에 있습니다. | 중복 삽입 경합 및 재시도 통합 테스트, 리뷰 |
| 도메인 모델에 자기 상태의 규칙을 둡니다. 여러 도메인 값이 필요한 할인 안분·사용 판정은 상태와 외부 의존이 없는 도메인 서비스에 둡니다. application이 값을 조회해 전달하고 처리 순서를 조율합니다. | 단위 테스트, `LayerRuleTest`, 리뷰 |
| 경합의 승자를 가리는 상태 전이와 재고 차감은 포트의 조건부 UPDATE나 비관 잠금으로 처리합니다. application은 갱신 성공 여부를 분기합니다. 주문의 `startPaying`·`expire`처럼 경쟁하는 전이를 단순 조회 후 저장으로 바꾸면 승자 보장이 달라집니다. | 실DB 경합 테스트로 승자 수와 패자의 부수 효과를 확인합니다. |
| 도메인 모델과 JPA 엔티티는 분리합니다. 어댑터의 영속성 경계 안에서 `toDomain()`·`from(...)` 등으로 변환하고, 도메인 변경은 포트 호출로 명시적으로 저장합니다. 일반 저장은 Spring Data JPA, 동적·조건부 쿼리는 Querydsl을 사용합니다. `SKIP LOCKED`·`GET_LOCK` 등 MySQL 기능이 필요하면 네이티브 쿼리를 사용합니다. Flyway가 스키마를 관리하고 JPA는 `ddl-auto: validate`로 검증합니다. | `LayerRuleTest`, DB 통합 테스트, 리뷰 |
| 같은 행의 관리 엔티티 변경과 벌크·JDBC 갱신은 가급적 한 작업에서 섞지 않습니다. 섞으면 관리 엔티티의 변경을 먼저 `flush`하고 벌크 갱신 뒤 `clear` 후 재조회하거나 해당 엔티티를 `refresh`합니다. 갱신 전 스냅샷만 필요하면 알림 임대처럼 먼저 값으로 변환하고 기존 관리 엔티티를 다시 사용하지 않습니다. 신규 행의 중복 충돌을 그 작업에서 드러내야 하면 `persist` 후 `flush`합니다. | 쓴 뒤 다시 읽는 통합 테스트, 중복 삽입 경합 테스트, 리뷰 |

## 도메인 이벤트와 잠금 순서

재고 복구와 outbox 기록처럼 같이 성공해야 하는 작업은 호출 순서와 잠금 순서가 보이는 직접 호출을 기본으로 합니다. 이벤트를 쓰려면 실행 시점과 트랜잭션 참여를 명시합니다. 동기 `@EventListener`는 발행 시점에 실행합니다. `BEFORE_COMMIT`은 활성 트랜잭션이 보장되는 발행점에서 커밋 직전에 실행합니다. 전달 유실을 허용할 수 없는 후속 작업은 같은 트랜잭션에 outbox를 기록합니다. application에서 `ApplicationEventPublisher`를 쓰려면 먼저 `LayerRuleTest`의 application 허용 타입에 명시해야 합니다.

아래 화살표는 현재 코드에서 잠금이나 쓰기가 일어나는 순서를 나타냅니다. 잠금을 잡지 않는 조회는 표에서 생략합니다.

| 흐름 | 현재 잠금·쓰기 순서 | 검사 방법 |
|---|---|---|
| `PlaceOrderService` | 사용자 장바구니 행 → 기존 PENDING 주문 행 → 새 주문과 품목 삽입 → 복구·차감 대상 상품 행을 ID 순으로 잠금 → 이전 주문 만료 처리 → 재고 조건부 차감. `READ COMMITTED`에서 기존 주문이 없을 때도 장바구니 행이 같은 사용자의 요청을 직렬화합니다. 기존 PENDING 주문은 `FORCE INDEX (ix_user_status)`로 그 사용자의 행만 잠급니다. 옵티마이저가 `ix_status_deadline`을 고르면 모든 사용자의 PENDING 행을 보조 인덱스 → PK 순으로 잠그고, 주문 PK를 먼저 잠근 뒤 같은 행의 상태 인덱스를 고치는 승인 시작과 교착합니다. | `PlaceOrderServiceIT`(다른 사용자의 승인 시작과 동시 실행), SQL과 격리 설정 리뷰 |
| `OrderExpiryHandler` | 주문 조건부 전이 → 상품 재고 복구(ID 순) → 주문 사건 기록 → 결제 시도 조건부 갱신 → 해당 시도의 쿠폰 해제 outbox 기록. 주문 대체 흐름에서는 주문과 상품 잠금을 앞 단계에서 확보합니다. | 만료와 승인 시작의 실DB 경합 테스트, 롤백 리뷰 |
| `ConfirmPaymentService`·`PaymentResultHandler` | 승인 시작은 주문 → 결제 시도 → 주문 수량별 할인 갱신입니다. 승인 결과는 주문 → 결제 시도 → 상태·쿠폰 outbox·주문 사건 기록 → 장바구니 갱신 순입니다. 거절 결과는 주문을 PENDING으로 되돌리고 시도 해제와 사건을 기록합니다. | `ConfirmPaymentServiceIT`, 주문 생성과 결제 반영의 동시 실행 검증 |
| `CancelOrderService` | 첫 트랜잭션은 주문 → PG 취소 의도 기록입니다. 둘째는 주문을 다시 잠금 → 취소 기록 조회·PG 호출·완료 기록 → 주문 수량 갱신 → 상품 재고 복구(ID 순) → 마지막 수량이면 결제 시도·쿠폰 복원 outbox 갱신 → 주문 사건 기록 순입니다. | `CancelOrderServiceIT`, 실패 후 재시도와 동시 실행 검증 |

보류 주문 승인 취소와 거래 대사의 망취소도 PG 취소 예외에 해당합니다. 두 경로 모두 먼저 취소 의도를 커밋하고, 다시 주문을 잠근 뒤 PG를 호출합니다.

잠금·이벤트 경계를 바꾸면 같은 행을 만지는 두 흐름을 함께 실행해 결과와 롤백을 확인합니다. 주문 서비스의 대사·만료·보류 취소·사건 정리 배치는 MySQL `GET_LOCK`을 사용합니다. 릴레이는 여러 인스턴스가 임대로 작업을 나눕니다.

## 외부 호출 장애 처리

외부 호출마다 「실패하면 무엇을 하나」를 먼저 정하고, 서킷 브레이커는 그것으로 모자란 곳에만 둡니다. Resilience4j(`resilience4j-spring-boot4`)를 씁니다.

| 호출 | 지금 처리 | 서킷 브레이커 | 열렸을 때 |
|---|---|---|---|
| order → coupon `reserve`(사용자 대기) | HTTP 타임아웃 3초. 타임아웃·5xx는 결과 불명이라 해제 명령을 남김. 429 등 4xx는 처리되지 않은 거절(`Refused`)로 해제 명령 없이 시도를 닫음 | `coupon` | 보내지 않았으므로(`ReserveResult.NotSent`) 해제 명령 없이 시도를 닫고 503. 회복 직후 같은 주문을 다시 준비할 수 있음 |
| order → coupon 명령 발행(confirm·release·restore) | Kafka 발행 타임아웃 3초. 실패는 `PENDING`으로 되돌리고 시도 +1·백오프. 결과가 없으면 결과 기한이 지나 같은 `commandId`로 재발행 | 두지 않음(Kafka 발행) | — |
| order → 토스페이먼츠 confirm | `PAYING`을 커밋한 뒤 호출, 타임아웃은 결과 불명으로 대사가 마무리 | `tosspayments` | 이번 호출은 보내지 않았으므로 503(`PG_UNAVAILABLE`). 대사가 PG를 부르기 전에 시도를 조건부 `touch`로 집으므로, `PAYING` 이후 대사가 건드리지 않은 시도만 `READY`·주문 `PENDING`으로 되돌림. 대사가 집은 시도는 대사가 결과를 반영. 자동 재시도는 하지 않고, 대사의 재승인은 결과 불명으로 남겨 다음 회차로 |
| order → 토스페이먼츠 취소 | 저장한 키·금액·사유로 재시도 | `tosspayments` | `PgUnavailableException`으로 트랜잭션을 되돌려 다음 회차로(사용자 취소 요청은 503). 14일 재전송 창은 의도 기록 시각부터 세므로, 막힌 채 14일이 지나면 사람 확인으로 넘어감(전송 시각을 PG 호출 전에 따로 커밋하려면 취소 트랜잭션 구조를 바꿔야 해 후속) |
| notification → 문자·푸시 업체 | 실패마다 시도 횟수 증가, 5번이면 DEAD | `message-vendor` | 보내지 않고 시도 횟수도 올리지 않고 `PENDING`으로 미룸(업체 장애가 알림을 DEAD로 만들지 않게) |
| Redis · Kafka 발행 | 짧은 타임아웃과 503, outbox·재발행 배치 | 두지 않음 | — |

- 설정: `COUNT_BASED` 10회, 최소 5회, 실패율 50%, 열림 30초, 반열림 3회.
- 실패로 세는 것은 5xx·타임아웃·연결 실패·429뿐입니다. 업무 거절(4xx)은 성공으로 셉니다.
  - `coupon`: `CouponUnavailableException`(연결 실패·타임아웃)과 `CouponFailurePredicate`(응답 5xx·429)
  - `tosspayments`: `TossPaymentsFailurePredicate`(`PgTimeoutException`, `TossPaymentsApiException` 중 5xx·429)
  - `message-vendor`: `MessageSendFailedException`
- `register-health-indicator: false`. 회로가 열렸다고 서버를 죽이지 않습니다.
- 브레이커는 infra 어댑터(`CouponAdapter`·`TossPaymentsAdapter`·`MessageVendorAdapter`) 안에서 `CircuitBreakerRegistry`로 꺼내 감싸고, `CallNotPermittedException`은 port의 결과나 예외(`ReserveResult.NotSent`·`PgUnavailableException`·`MessageVendorUnavailableException`)로 번역합니다. 차단은 「보내지 않음」이라 결과 불명·발송 실패와 구분합니다. application은 Resilience4j를 모릅니다.
- 재시도(`Retry`)는 넣지 않습니다. 재시도는 outbox 릴레이·대사·재발행 배치가 이미 맡고 있고, 결제 승인은 자동 재시도하지 않습니다. 격벽·TimeLimiter도 HTTP 클라이언트 타임아웃과 브레이커로 충분해 두지 않습니다.
- 브레이커마다 열림 → 빠른 실패 → 반열림 복구를 통합 테스트로 확인합니다. 반열림은 레지스트리로 전환하고, 테스트마다 레지스트리를 초기화합니다.

## 서버 분리와 내부 호출

| 결정 | 내용 |
|---|---|
| 배포 단위 | gateway, user, order, coupon, notification. order와 coupon은 같은 jar를 api와 worker 두 벌로 띄웁니다. 결제·상품·장바구니·대사는 order에서 떼지 않습니다 |
| api·worker | `commerce.role`이 `all`(기본, 속성이 없으면 전부)·`api`(컨트롤러만)·`worker`(스케줄러·Kafka 소비자만)를 고릅니다. 예: `java -jar order-service.jar --commerce.role=worker`. 서비스 `app/config/`의 `@ApiOnly`·`@WorkerOnly`가 `RoleCondition`을 걸고, 값이 틀리면(`wroker`) 기동에 실패합니다. `ArchitectureTest`는 `@RestController`가 `@ApiOnly`를, `presentation/scheduler`·`presentation/consumer` 클래스가 `@WorkerOnly`를 달았는지 확인하고, 역할 테스트(`OrderRoleTest`·`CouponRoleTest`)가 스케줄링을 켜는 설정까지 포함해 역할별 빈 정의를 확인합니다. 기존 `commerce.jobs-enabled`·`coupon.jobs-enabled`는 역할과 별개로 스케줄러만 끄는 스위치(테스트용)입니다. worker도 웹 서버는 떠 있고 컨트롤러가 없어 404입니다. notification은 나누지 않습니다 |
| 나누는 기준 | 트래픽 모양이 달라 따로 늘려야 할 때, 한쪽이 죽어도 다른 쪽이 살아야 할 때, 보안 경계가 다를 때. 같은 트랜잭션·잠금으로 묶인 것은 나누지 않습니다 |
| 동기 내부 호출 | REST(HTTP + JSON)를 씁니다. gRPC는 동기 호출이 여러 갈래로 늘거나 부채꼴 호출이 생기거나 내부 호출 지연이 p99를 좌우할 때 바꿉니다. 바깥 API는 REST로 둡니다 |
| 비동기 | Kafka. 쿠폰 확정 계열은 Kafka 명령으로 옮겼고 동기 내부 호출은 `reserve` 하나입니다 |
| gateway | Spring Cloud Gateway Server WebFlux(Spring Cloud `2025.1.5`, Gateway `5.0.5`, 포트 8000). Redis 요청 제한(`RequestRateLimiter`)이 WebFlux에만 내장이라 이 유형을 골랐고, `2026.0`(Gateway 5.1)은 Boot 4.2용이라 쓰지 않습니다. 라우트는 `gateway.yml`의 바깥 API뿐이고 경로 우회는 `PathGuardFilter`가 400으로 막습니다. 업스트림은 `spring.cloud.discovery.client.simple.instances.<서비스>[n].uri`와 `lb://`로 가리키고 order는 라운드 로빈입니다. Gateway `Retry` 필터를 두지 않습니다(결제 승인 POST). 외부에는 gateway만 열고 서비스 포트는 사설 네트워크에 둡니다 |
| 요청 제한 | gateway가 맡습니다. 접속 주소 키로 가입·로그인(`POST /users`, `POST /auth/tokens`)은 초당 2·버스트 10, 선착순 입장·대기열(`/coupon-templates/*/entries/**`, `/coupon-templates/*/queue/**`)은 초당 20·버스트 40이고 넘으면 429입니다. 값은 `commerce.rate-limit.account.*`·`commerce.rate-limit.first-come.*`로 바꿉니다. Redis가 죽거나 멈추면 제한 없이 통과합니다(요청을 막지 않음, Redis 타임아웃 200ms). `X-Forwarded-For`는 믿지 않습니다. 쿠폰의 서버별 상한(`LocalRateLimitConfig`)은 그대로 둡니다 |
| 인증 | 서비스마다 JWT를 검증하고 gateway는 검증하지 않습니다. gateway는 `Authorization`을 그대로 전달하고, 쿠폰 `/internal/**`의 서비스 토큰도 그대로입니다 |
| 한계 | 토큰 발급을 직접 구현했습니다. 운영이라면 IdP나 Spring Authorization Server를 씁니다. refresh 토큰·로그아웃·키 회전은 없습니다 |

### 서버 분리의 알려진 한계

| 한계 | 지금 처리 |
|---|---|
| 제한 키가 접속 주소라 LB·프록시 뒤에서는 모든 클라이언트가 한 키로 뭉칩니다 | LB가 `X-Forwarded-For`를 붙이는 환경이면 신뢰할 프록시를 정해 `KeyResolver`를 바꿔야 합니다. 로컬·단일 호스트에서는 그대로 동작합니다 |
| order 인스턴스 목록이 정적이고 헬스 체크가 없습니다 | 죽은 인스턴스도 설정에서 빼기 전까지 라운드 로빈 몫을 받습니다. 운영 디스커버리나 LB 헬스 체크는 후속입니다 |
| Redis 장애 중 제한 요청마다 ERROR 로그와 스택이 남습니다 | 알림 신호로 쓰거나 로그 레벨을 조정합니다 |
| gateway가 `/.well-known/jwks.json`을 바깥에 공개합니다 | 공개 키라 의도한 것입니다. 보호가 필요하면 따로 정합니다 |
| `PathGuardFilter`는 `[\w~-]`와 이름 중간의 `.`만 허용합니다 | 경로에 인코딩 문자나 `;`가 필요해지면 정규식을 넓힙니다 |
| 역할 테스트는 빈 정의만 만들고 인스턴스를 만들지 않습니다(`DefinitionOnlyContext`). E2E는 `all`로만 뜹니다 | worker 빈을 api 빈이 주입하는 오류와 api·worker를 따로 띄운 흐름은 자동 검증하지 않습니다. 표식이 붙은 빈을 다른 main 코드가 참조하지 않는 것은 확인했습니다 |
| 서비스 포트가 바깥에 열리면 gateway의 요청 제한·경로 차단을 건너뜁니다 | 서비스의 JWT·관리자·내부 토큰 검사는 그대로 적용됩니다. 배포에서 gateway만 공개합니다 |
| 공개 웹훅 `POST /webhooks/toss`에는 요청 제한이 없고 시도마다 PG 조회가 일어납니다 | 서명이 없다는 기존 결정을 따릅니다. 필요하면 웹훅 전용 제한을 따로 둡니다 |
| gateway에 요청 본문 상한·읽기 기한을 두지 않았습니다 | 외부 LB가 맡는다고 봅니다 |
| 제한 키가 IPv6는 주소 단위입니다. 가입과 로그인은 한 버킷을 나눠 씁니다 | 프리픽스 집계와 라우트 분리는 필요할 때 정합니다 |
| 제한 라우트는 YAML 순서로 범용 라우트보다 앞에 둡니다(`GatewayRoutesTest`가 순서를 확인) | 경로마다 429를 확인하는 E2E는 일부 경로만 있습니다 |
| Redis 장애 테스트는 연결 거부만 봅니다 | 응답이 멈춘 경우는 직접 확인했고(요청당 약 250ms 지연 뒤 통과) 자동 테스트는 없습니다 |
| `commerce.role`이 빈 값이면 `all`로 풀립니다(틀린 값은 기동 실패) | 두 역할을 모두 켜는 쪽이라 데이터가 틀어지지는 않습니다 |
| 서비스 전용 설정 키가 `commerce.`를 공유합니다. order의 `commerce.coupon-base-url`·`commerce.pay-limit`·`commerce.jobs-enabled` 등과 gateway의 `commerce.rate-limit.*`가 서비스 공통 키(`commerce.role`, `commerce.internal-service-token`)와 같은 접두사를 쓰고, 스케줄러 스위치 `jobs-enabled`는 `commerce.`·`coupon.`·`notification.`로 갈립니다 | 키가 yml·테스트·로드테스트 스크립트에 흩어져 있고 하나라도 놓치면 조용히 기본값으로 돌아가 이번 이름 변경에서는 옮기지 않았습니다. 옮길 때는 `order.*`·`gateway.*`로 나누고 키마다 값이 바인딩되는지 테스트로 확인합니다 |
| 관리자 API(`POST /products`, `POST /coupon-templates`)의 익명·일반 사용자 거부는 서비스 테스트가 확인하고 gateway 경유 E2E는 관리자 성공만 봅니다 | 권한 판정은 서비스에만 있습니다 |
| 제한 응답에 `X-RateLimit-*` 헤더가 실립니다 | 값은 비밀이 아닙니다 |

### 이름 변경의 알려진 한계

| 한계 | 지금 처리 |
|---|---|
| 주문·gateway의 설정 파일 이름이 `application.yml`에서 `<서비스>.yml`(`spring.config.name`)로 바뀌었습니다. `./config/application.yml`을 쓰던 배포는 그 파일을 읽지 못합니다 | 이 저장소는 배포 설정을 추적하지 않고 coupon·notification·user는 이미 같은 방식입니다. 외부 설정 파일 이름을 `<서비스>.yml`로 바꿔 배포합니다 |
| Kafka DLT 레코드의 예외 헤더(`kafka_dlt-exception-*`)와 로거 이름은 패키지 이름을 담아 루트 패키지 변경으로 값이 바뀌었습니다(`…notification.Dlt`는 `…notification.DeadLetter`가 됨) | 진단용이고 읽는 소비자가 없습니다. 저장소 밖의 로그 검색·알림 규칙은 새 이름으로 고쳐야 합니다 |
| `reconciliation_items.ours`는 `InternalPayment.toString()`을 저장하므로 이름 변경 전 행은 `OurPayment(`, 이후 행은 `InternalPayment(`로 시작합니다. 대사 로그의 `ours=`도 `internal=`로 바뀌었습니다 | 사람이 읽는 진단 값이고 읽어서 해석하는 코드가 없습니다. 열 이름은 적용된 마이그레이션이라 유지합니다 |
| 포트 이름의 자동 검사(`ArchitectureTest`)는 `application/port` 아래 최상위 타입의 `Repository`·`Port` 접미사만 봅니다. `PublishPort` 구분과 그 폴더 밖에 둔 포트는 보지 못합니다 | 리뷰가 봅니다([DTO·폴더 배치표](dto.md)) |
| ArchUnit 동결 저장소가 `allowStoreCreation=true`라 규칙 설명(키)이 어긋나면 위반이 조용히 다시 동결됩니다 | 이번 변경에서 재동결 흔적은 없었습니다(`git status`로 확인). 정적 분석 도입 단계에서 다시 정합니다 |
| 선착순 Redis 키 접두 `fc:`는 약어지만 문자열 키이고, 진행 중인 행사의 대기 순번·입장권이 배포 중 끊기지 않게 유지합니다 | 바꾸려면 진행 중인 행사가 없을 때 키를 옮깁니다 |
