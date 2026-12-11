업무 규칙은 단위 테스트로 확인하고, 잠금·커밋·전달 계약은 실제 인프라에서 검증합니다.

# 테스트

| 층 | 위치와 도구 | 확인하는 것 |
|---|---|---|
| 단위 | 각 모듈의 `src/test/`, Kotest·MockK, Docker·Spring 컨텍스트 없이 서비스 모듈의 `test`(루트 `./gradlew test`는 `tests:system`의 `EngineVersionIT`가 컨테이너를 띄워 Docker가 필요) | 도메인 규칙과 유스케이스 분기. 소비자 메시지의 입력 검증·파싱 사례(깨진 JSON·필수 필드 없음·`schemaVersion` 등)는 단위 시험(`UsageResultMessageTest`·`UsageCommandListenerTest`)이 사례별로 보고, 통합(`CouponReplyListenerIT`·`UsageCommandListenerIT`)은 DLT 경로를 예외 종류별 대표 하나씩만 둡니다 |
| 통합·API | 각 서비스 모듈의 `src/integrationTest/`(`<서비스>/<모듈>/src/integrationTest/kotlin/…`), `commerce.integrationtest`의 `integrationTest` 스위트(`./gradlew integrationTest`, `check`가 포함), Testcontainers. 컨테이너·Spring 컨텍스트·실제 인프라를 띄우는 시험과 그 기반 클래스·스텁·`application-test.yml`은 여기에, 그 밖은 `src/test/`에 둡니다. `tests/support`(MySQL·Kafka·Valkey·OpenSearch(nori 이미지) 컨테이너·이미지·`DataCleaner`·`Http`(REST Assured)·`TestJwt`·`JwksStub`·`KafkaSupport`·`TopicReader`·`valkeyCli`·`StubHttpServer`·`TestClock`·`eventually`·`ApiContract`)를 쓰고, 앱 하나를 `<서비스>IntegrationTest`(HTTP 시험은 이 기반 클래스의 `<서비스>Api`)로 띄웁니다. `<서비스>Api`는 `Http(contract = ApiContract.of("<서비스>"))`라 모든 호출의 상태·본문이 `docs/contracts/openapi/<서비스>.yaml`과 다르면 실패하고(계약에서 일부러 벗어나는 호출만 `withoutContract()`), 서비스마다 `RouteContractTest`가 컨트롤러의 경로·메서드를 계약과 대조합니다([API·메시지 계약](contracts.md)). order 시험은 `services/order/boot/src/integrationTest/`의 `OrderIntegrationTest`(order 앱·MySQL·Kafka, `FaultyXxx`·`TestBeans`·`SqlInterceptor`는 같은 곳)로 돌립니다. 쿠폰은 `CouponSimulator`(`/internal/v1/coupons/{id}/reserve`·`/internal/v1/coupons/discounts` REST와 `coupon-usage-commands` 소비·`coupon-usage-results` 발행, 만료·거절·지연(`whileStopped`)·유실(`loseResults`) 모드, 입출력 모양은 `contracts/coupon-internal-usages`·`coupon-internal-discounts`(할인 계산 `GET /internal/v1/coupons/discounts`)·`coupon-usage-results` fixture와 `CouponSimulatorTest`가 대조하고(`coupon-internal-discounts`는 실제 쿠폰의 `CalculateDiscountsApiTest`도 같은 fixture로 맞춰 봄), 확정·해제·복원 흐름은 `contracts/coupon-usage-scenarios/v1/scenarios.json` 한 파일을 `CouponSimulatorTest`와 실제 쿠폰의 `UsageCommandListenerIT`가 같은 결과 fixture로 맞춰 보므로 시뮬레이터가 어긋나면 시험이 실패)가, 알림은 `order-events` 토픽 직접 읽기가 대신합니다. gateway는 `services/gateway/boot/src/integrationTest/`에서 Valkey 컨테이너와 업스트림 스텁(`UpstreamStub`, 상태·본문만)으로 같은 JVM에 gateway를 띄워 429·`/internal` 404·경로 우회 400·catalog 라우트·관리 포트를 `GatewayApiTest`·`CatalogGatewayApiTest`·`GatewayManagementTest`로 봅니다(WebFlux라 서블릿 시험 의존을 섞지 않음). 소비자가 있는 서비스는 메시지를 읽는 모델이 모르는 필드가 더해져도 읽는지를 order·coupon·notification은 `ConsumerOpenModelIT`로, catalog는 Spring 컨텍스트 없이 엄격한 mapper로 읽는 `ConsumerOpenModelTest`로 봅니다 | DB 전이, 트랜잭션, 외부 연동, 장애 후 복구, HTTP 상태, 공개 오류 코드, 응답 JSON |
| 경계 규칙 | `tests/system/…/system/support/`(서비스 클래스를 읽기만 하고 앱을 띄우지 않음) | `ArchitectureTest`(ArchUnit, 동결 없이 엄격하게)가 계층 방향·서비스 경계·배치·유스케이스 모양·이름과 파일을, `CodeRuleTest`가 소스 텍스트 모양(주석·본문·Controller 형태·SQL)을 확인합니다. 새 서비스는 `ArchitectureTest`의 서비스 목록에 넣어야 계층·경계 규칙에 들어가고, 이름·파일·대기 규칙은 gateway·`tests:support`·모든 모듈의 main·test 클래스까지 읽습니다(`:tests:system:test`가 각 모듈의 `classes`·`testClasses`에 의존). |
| E2E | `tests/system/…/e2e/`, `./gradlew e2eTest` | `e2eTest`가 서비스 bootJar를 모두 만들고, `E2eEnv`가 각각을 별도 프로세스(`ServiceProcess`, `test` 프로필, 로그 `tests/system/build/e2e-<이름>.log`)로 띄웁니다: gateway(일반, 제한이 엄격한 앞문, Redis에 닿지 않는 앞문 세 대)·user·쿠폰·알림·catalog와 주문 서버 둘(첫째는 모든 역할로 gateway 뒤에서 일하고, 둘째는 스케줄러(`commerce.jobs-enabled=false`)와 Kafka 리스너 자동 시작을 끄고 gateway 없이 동시 주문 시험이 HTTP로만 직접 부름)·display 서버 둘. 가입 → 로그인 → 주문 → 결제 → 쿠폰 → 알림을 gateway 앞문으로 HTTP만 써서 확인하고(`e2e/steps/`의 단계 객체), 토스 인증과 장애 주입은 주문 서버의 `/dev/toss/**`(`FakePg`)를 사용합니다. E2E가 별도 포트에 띄운 두 모의 HTTP 서버에서 주문 서버들이 같은 PG 장부를 조회하고 알림 서비스가 회원의 가입 주소로 메일을 접수하는지 확인합니다. SQL fixture는 JDBC로 다룹니다. 쿠폰 서비스를 멈췄다 켜는 시험(`CouponCommandDeliveryEndToEndTest`)과 관리 포트(`ManagementPortEndToEndTest`, 서비스마다 `--management.server.port`)·user 토큰 모양(`UserTokenEndToEndTest`)도 여기서 봅니다 |

Prometheus처럼 JSON이 아닌 HTTP 응답은 같은 `Http`의 `getText()`로 읽습니다.

## 실행 단계

편집 중에는 바꾼 서비스의 `./gradlew :services:<서비스>:<모듈>:test`(Docker 없음), 작업 단위가 끝나면 `./gradlew test integrationTest`, 병합 전에는 `./gradlew check e2eTest`를 돌립니다.

## 단언의 범위

반환값, 저장 상태, 외부 요청과 이벤트 중 요구사항이 정한 결과를 단언합니다. 호출 횟수와 순서는 중복 승인 방지, 같은 행의 잠금 순서, 외부 장애 시 미전송처럼 그 자체가 계약일 때 검증합니다. 확인하려는 부수 효과를 이름과 단언에 구체적으로 드러냅니다.

새 테스트의 이름과 단언을 보고 어떤 회귀를 잡는지 설명할 수 있어야 합니다. 다른 테스트가 같은 입력과 경계에서 같은 결과를 확인한다면 한 곳에서 검증합니다. 픽스처의 전제는 그 픽스처를 사용하는 사례에서 확인합니다.

회귀를 관찰할 수 있는 가장 낮은 층에 사례를 둡니다. 결제 기한의 직전과 정각은 주입 시계와 실DB로 검증하고, E2E는 대상 주문의 기한을 지난 값으로 준비한 뒤 실제 스케줄러를 거쳐 쿠폰·알림까지 전달되는지 확인합니다. 여러 프로세스의 연결, 전달 복구, 권한 경계가 실패의 원인이 될 때는 그 경계를 테스트에 포함합니다.

## 시간·경합·공유 상태

| 규칙 | 검사 방법 |
|---|---|
| 저장 시각·만료·업무 판정에는 주입한 UTC `Clock`을 쓰고 통합 테스트는 `TestClock`으로 업무 시간을 움직입니다(Redis 만료 계산도 같은 시계). 경과 시간·시간 제한은 `System.nanoTime()` 등 단조 시계입니다. | 만료 경계 테스트, `ArchitectureTest`(main의 `now()` 직접 호출, `@Bean` 밖의 `Clock.systemUTC()`), 리뷰 |
| 기한·lease는 주입한 `MonotonicClock`(order의 outbox 릴레이 기한, display의 조립 기한·지면 머리 lease)으로 재고 시험은 가짜 시계로 건너뜁니다. ShedLock keep-alive 연장은 `keepAliveLockProvider(dataSource, extender)`에 실행기를 주입하고 `shedlock.lock_until`을 앞당겨 시험합니다. 소비자 재시도 백오프는 `XxxProperties`(`coupon.kafka.consumer-backoff.*`·`notification.consumer-backoff.*`)로 받아 시험 앱에서만 줄입니다. | `RelayOrderEventsServiceTest`, `SchedulerLockIT`, 리뷰 |
| 「없음」을 확인하려고 고정 창을 기다리지 않습니다(`consistently`는 꼭 필요할 때만). 같은 키의 기록은 한 파티션에 순서대로 처리되므로 뒤따라 보낸 기록의 결과가 정해진 순서로 오는지로 확인합니다. | 리뷰 |
| 소비자를 띄우는 시험은 토픽을 소비자가 기대하는 파티션 수로 먼저 만들고(예: `CatalogIntegrationTest.createTopics()`), 시작 시험도 Kafka 주소를 줘야 KafkaAdmin이 40초를 기다리지 않습니다. 컨텍스트를 닫을 때 진행 중인 스케줄러 작업이 있으면 종료가 최대 30초 기다리므로 작업을 붙잡는 latch는 닫기 전에 풉니다. | 리뷰 |
| 비동기 테스트에는 `eventually`처럼 제한 시간과 실패 진단이 있는 공용 대기 함수를 씁니다. 고정 `Thread.sleep`은 두지 않습니다. 공용 폴링은 준비 상태를 조건으로 확인합니다. | `ArchitectureTest`(모든 모듈의 시험 클래스에서 `Thread.sleep`·`TimeUnit.sleep`은 `POLLING_HELPERS`에 적은 함수에서만 허용, 지금은 허용 목록이 비어 있고 시험은 `tests/support`의 `eventually`·`consistently`를 씀), 조건 대기는 리뷰 |
| 동시성 결함은 고치기 전에 실패하는 테스트로 재현합니다. 배리어·래치로 실행을 맞추고 필요하면 DB 잠금 대기를 확인하며, 승자 수·패자의 부수 효과·롤백·재시도 결과를 검증합니다. | 실DB 통합 테스트 |
| 상품·SKU를 쓰는 시험은 상품 id와 SKU id가 다른 데이터로 돌립니다(`OrderIntegrationTest`가 SKU id 시작값을 띄우고, `product()`는 기본 SKU 하나, `productWithSkus()`는 옵션 SKU 여러 개를 만듦). 잠금 SQL의 접근 순서는 `SqlInterceptor.recordingFirst`로 실제 생성된 SQL을 잡아 `EXPLAIN`(`PRIMARY` range, filesort 없음)으로 확인하고, 관리자·주문 경합은 `lockWaiters("skus")`로 대기를 확인한 뒤 커밋합니다. | `SkuLockPlanIT`, `SkuAdminRaceIT`, 리뷰 |
| 모듈에서만 쓰는 fixture는 가까운 `src/test/`(통합 시험만 쓰면 `src/integrationTest/`)에, 여러 모듈이 쓰는 도메인 객체 생성기는 core의 `src/testFixtures`에 두고(`java-test-fixtures`, 쓰는 쪽은 `testImplementation(testFixtures(project(":services:<서비스>:core")))`, 기본값이 있는 생성 함수만 두고 시험 하나의 사례별 값은 옮기지 않음), 공유 직렬화 시험 fixture(실제 메시지 예시이고 계약 명세는 `docs/contracts/`)는 `tests/support/src/main/resources/contracts/<토픽>/v1/`에 둡니다(`Contracts.fixture`로 읽고, 클래스패스 경로는 `/contracts/…`). | 리뷰, 생산자·소비자 계약 테스트 |
| 테스트마다 공유 DB·Redis·시계·더블을 초기화합니다(`OrderIntegrationTest`는 주문 ID 범위도 나눠 이전 사건의 늦은 소비가 섞이지 않게 함). `DataCleaner`는 행이 있는 테이블만 비우고(500행 이하는 `DELETE`, 넘으면 `TRUNCATE`) 자동 증가 값이 오른 테이블만 `AUTO_INCREMENT = 1`로 되돌려 TRUNCATE 직후와 같은 상태를 만듭니다. 그러려고 MySQL 컨테이너는 `information_schema_stats_expiry=0`으로 뜹니다. 같은 상태를 공유하는 테스트는 순차 실행하고, 병렬화하려면 상태를 테스트마다 격리합니다. | 초기화 코드와 병렬 설정 리뷰 |
| 통합·API 테스트의 토큰은 user 앱 없이 `tests/support`의 `TestJwt`로 서명하고 `JwksStub`을 `jwk-set-uri`로 줍니다(`Http.asUser(userId)`·`Http.asAdmin()`, 클레임을 직접 정할 때는 `TestJwt.signed(claims)`). 서버들이 실제 시각으로 만료를 검사하므로 이 토큰에는 `TestClock`을 쓰지 않습니다. user의 실제 발급과 모양이 같은지는 `UserTokenEndToEndTest`가 봅니다. 내부 서비스 토큰 값은 `InternalService.TOKEN`입니다. 테스트 앱은 `test` 프로필을 쓰고 값은 그 모듈 `src/integrationTest/resources/application-test.yml`에 둡니다(e2e의 jar 프로세스는 `tests/system/src/test/resources/e2e/<서비스>-test.yml`을 `spring.config.additional-location`으로 받고, 실제 시간이 흐르는 e2e의 대기를 줄이는 주기·서킷 열림 시간 같은 값도 여기에 둠). | 리뷰 |
| 컨텍스트 애노테이션과 `@DynamicPropertySource`는 공용 기반 클래스에 둡니다. 테스트 메서드 이름은 상황과 기대 결과를 알 수 있는 한국어 문장으로 씁니다. E2E는 읽기 쉬우면 클래스 이름도 한국어로 쓸 수 있습니다. 이름을 바꾸면 Gradle 테스트 필터에 포함되는지 확인합니다. | 리뷰, 변경한 테스트 실행 |
