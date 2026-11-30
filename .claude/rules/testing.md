업무 규칙은 단위 테스트로 확인하고, 잠금·커밋·전달 계약은 실제 인프라에서 검증합니다.

# 테스트

| 층 | 위치와 도구 | 확인하는 것 |
|---|---|---|
| 단위 | 각 모듈의 `src/test/`, Kotest·MockK | 도메인 규칙과 유스케이스 분기 |
| 통합 | `tests/system/src/test/kotlin/com/commerce/<서비스>/application/`·`infra/`, `AbstractIntegrationTest`, Testcontainers. 서비스 모듈로 옮긴 시험은 `<서비스>/<모듈>/src/test/`에 두고 `commerce.integrationtest`로 `tests/support`(MySQL·Kafka·Valkey·OpenSearch(nori 이미지) 컨테이너·이미지·`DataCleaner`·`Http`·`TestJwt`·`JwksStub`·`KafkaSupport`·`TopicReader`·`MessageSignature`·`valkeyCli`·`StubHttpServer`·`TextHttp`·`TestClock`·`eventually`)를 씁니다. order 시험은 `services/order/app/src/test/`의 `OrderIntegrationTest`(order 앱·MySQL·Kafka, `FaultyXxx`·`TestBeans`·`SqlInterceptor`는 같은 곳)로 돌립니다. 쿠폰은 `CouponSimulator`(`/internal/v1/coupons/{id}/reserve` REST와 `coupon-usage-commands` 소비·`coupon-usage-results` 발행, 만료·거절·지연(`whileStopped`)·유실(`loseResults`) 모드, 입출력 모양은 `contracts/coupon-internal-usages`·`coupon-usage-results` fixture와 `CouponSimulatorTest`가 대조)가, 알림은 `order-events` 토픽 직접 읽기가 대신합니다. gateway는 `services/gateway/app/src/test/`에서 Valkey 컨테이너와 업스트림 스텁(`UpstreamStub`, 상태·본문만)으로 같은 JVM에 gateway를 띄워 429·`/internal` 404·경로 우회 400·catalog 라우트·관리 포트를 `GatewayApiTest`·`CatalogGatewayApiTest`·`GatewayManagementTest`로 봅니다(WebFlux라 서블릿 시험 의존을 섞지 않음) | DB 전이, 트랜잭션, 외부 연동, 장애 후 복구 |
| API | `…/<서비스>/presentation/`, `AbstractApiTest`(서비스 모듈로 옮긴 시험은 그 모듈의 `<서비스>IntegrationTest`) | HTTP 상태, 공개 오류 코드, 응답 JSON |
| 인수 | `…/<서비스>/acceptance/`, 공용 단계 `system/support/acceptance/` | 여러 단계에 걸친 사용자 흐름 |
| 경계 규칙 | `tests/system/…/system/support/`, `src/test/resources/boundary/` | `LayerRuleTest`(허용 목록 `layer-allowlist.txt`)와 `ArchitectureTest`(ArchUnit, 동결 저장소 `archunit-store`)가 계층·서비스 경계·배치를, `CodeRuleTest`가 소스 모양을 확인합니다. 새 서비스는 두 테스트의 서비스 목록에 넣어야 검사되고, gateway와 각 모듈의 단위 테스트는 ArchUnit이 읽지 않습니다. 동결 저장소는 자동으로 바뀌지 않으므로 위반을 고친 변경에서 `archunit-store`와 `layer-allowlist.txt`의 대응 줄을, 규칙 설명을 바꾸면 `stored.rules`의 설명 줄도 같이 고칩니다(안 고치면 `StoreUpdateFailedException`). |
| E2E | `…/e2e/`, `./gradlew e2eTest` | gateway(bootJar 세 대: 일반, 제한이 엄격한 앞문, Redis에 닿지 않는 앞문)와 주문 서버 두 대·display 서버 두 대(전용 Redis)·쿠폰·알림·사용자 서버를 띄워 가입 → 로그인 → 주문 → 결제 → 쿠폰 → 알림을 gateway 앞문으로 HTTP만 써서 확인합니다(가짜 PG `/dev`와 SQL fixture는 직접 호출). 전시는 `DisplayExhibitionEndToEndTest`가 gateway 경유 편성 → 공개 → 철회와 두 display 주소 직접 폴링·인가·429를 봅니다 |

## 시간·경합·공유 상태

| 규칙 | 검사 방법 |
|---|---|
| 저장 시각·만료·업무 판정에는 주입한 UTC `Clock`을 쓰고 통합 테스트는 `TestClock`으로 업무 시간을 움직입니다(Redis 만료 계산도 같은 시계). 경과 시간·시간 제한은 `System.nanoTime()` 등 단조 시계입니다. | 만료 경계 테스트, `ArchitectureTest`(main의 `now()` 직접 호출, `@Bean` 밖의 `Clock.systemUTC()`), 리뷰 |
| 비동기 테스트에는 `eventually`처럼 제한 시간과 실패 진단이 있는 공용 대기 함수를 씁니다. 고정 `Thread.sleep`은 두지 않습니다. 공용 폴링은 준비 상태를 조건으로 확인합니다. | `ArchitectureTest`(`tests/system`의 `Thread.sleep`은 `POLLING_HELPERS`에 적은 함수에서만 허용, 새 대기 함수는 거기에 추가), 모듈의 시험은 `CodeRuleTest`가 `Thread.sleep`·`TimeUnit.sleep` 호출을 막고 조건 대기는 리뷰 |
| 동시성 결함은 고치기 전에 실패하는 테스트로 재현합니다. 배리어·래치로 실행을 맞추고 필요하면 DB 잠금 대기를 확인하며, 승자 수·패자의 부수 효과·롤백·재시도 결과를 검증합니다. | 실DB 통합 테스트 |
| 상품·SKU를 쓰는 시험은 상품 id와 SKU id가 다른 데이터로 돌립니다(`OrderIntegrationTest`가 SKU id 시작값을 띄우고, `product()`는 기본 SKU 하나, `productWithSkus()`는 옵션 SKU 여러 개를 만듦). 잠금 SQL의 접근 순서는 `SqlInterceptor.recordingFirst`로 실제 생성된 SQL을 잡아 `EXPLAIN`(`PRIMARY` range, filesort 없음)으로 확인하고, 관리자·주문 경합은 `lockWaiters("skus")`로 대기를 확인한 뒤 커밋합니다. | `SkuLockPlanIT`, `SkuAdminRaceIT`, 리뷰 |
| 모듈에서만 쓰는 fixture는 가까운 `src/test/`에, 서비스 조립과 테스트 더블은 `tests/system/…/system/support/`에, 공유 직렬화 계약 fixture는 `tests/system/src/test/resources/contracts/<토픽>/v1/`에 둡니다(서비스 모듈로 옮긴 시험은 `Contracts.fixture`로 읽고, fixture를 `tests/support` 자원으로 옮기면 그 한 곳만 고침). | 리뷰, 생산자·소비자 계약 테스트 |
| 테스트마다 공유 DB·Redis·시계·더블을 초기화합니다(`OrderIntegrationTest`는 주문 ID 범위도 나눠 이전 사건의 늦은 소비가 섞이지 않게 함). 같은 상태를 공유하는 테스트는 순차 실행하고, 병렬화하려면 상태를 테스트마다 격리합니다. | 초기화 코드와 병렬 설정 리뷰 |
| 통합·API 테스트의 토큰은 `Http.asUser(userId)`·`Http.asAdmin()`이 `TestTokens`로 user 앱의 서명 키를 써서 발급합니다(클레임을 직접 정할 때는 `TestTokens.signed(claims)`). 서버들이 실제 시각으로 만료를 검사하므로 이 토큰에는 `TestClock`을 쓰지 않습니다. 서비스 모듈로 옮긴 시험은 user 앱 없이 `tests/support`의 `TestJwt`로 서명하고 `JwksStub`을 `jwk-set-uri`로 줍니다(user의 실제 발급과 모양이 같은지는 `UserTokenContractTest`가 봄). 이 `Http`도 `asUser`·`asAdmin`을 `TestJwt`로 제공하고, 내부 서비스 토큰 값은 `InternalService.TOKEN`입니다. 테스트 앱은 `test` 프로필을 씁니다. 값은 `tests/system/src/test/resources/*-test.yml`(모듈로 옮긴 서비스는 그 모듈 `src/test/resources/<서비스>-test.yml`)에 둡니다. | 리뷰 |
| 컨텍스트 애노테이션과 `@DynamicPropertySource`는 공용 기반 클래스에 둡니다. 테스트 이름은 동작과 결과가 드러나는 한국어 문장으로 씁니다. | 리뷰 |
