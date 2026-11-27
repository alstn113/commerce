같이 성공해야 하는 작업은 한 트랜잭션에서 직접 호출하고, 외부 호출과 재시도의 경계는 흐름마다 명시합니다.

# 아키텍처

이 파일은 항상 지킬 규칙입니다. 전송·Kafka는 [architecture-messaging.md](architecture-messaging.md), 빌드 type은 [architecture-build.md](architecture-build.md), 인증·gateway·서버 분리는 [architecture-edge.md](architecture-edge.md)를 봅니다.

## 서비스와 모듈

| 서비스 | 맡는 일 | 현재 영속성 |
|---|---|---|
| order | 상품(원본·상태·버전)·장바구니·주문, 결제·취소·대사, 쿠폰 명령·주문 사건·상품 사건 릴레이, 내부 읽기 API | MySQL `order_db`는 JPA + Querydsl을 사용합니다. |
| coupon | 쿠폰 발급·사용, 명령 기록, 선착순 응모·대기열 | MySQL `coupon_db`는 JPA + Querydsl을 사용합니다. 선착순 판정은 Redis Lua로 처리합니다. |
| notification | 주문 사건 수신, 알림 발송·재시도 | MySQL `notification_db`는 JPA + Querydsl을 사용합니다. |
| user | 가입·로그인, 액세스 토큰(JWT) 발급, 공개 키(JWKS) 제공 | MySQL `user_db`는 JPA를 사용합니다. 비밀번호는 BCrypt 해시만 저장합니다. |
| catalog | 상품 검색·인기 순위(읽기 전용). order 데이터는 Kafka와 내부 API로만 받고, 결과는 후보·파생 데이터라 가격·재고·결제는 order(DB)가 판정합니다 | DB 없음. 색인은 OpenSearch(별칭 `products`·`products-visible`), 점수·스냅샷은 랭킹 전용 Redis(`noeviction`)입니다. |
| gateway | 바깥 API 라우팅, 가입·로그인·선착순 입장의 요청 제한 | DB가 없습니다. 제한 카운터만 Redis에 둡니다. |

| 규칙 | 검사 방법 |
|---|---|
| 서비스는 각자의 DB를 소유합니다. 다른 서비스와는 HTTP·Kafka로 통신합니다. `system-test`에서 서비스를 조립하고, gateway는 bootJar를 별도 프로세스로 띄웁니다(E2E). | Gradle 모듈 설정 검토, 통합 테스트 |
| gateway는 `app` 모듈 하나입니다. core·infra·도메인이 없고 서비스 모듈을 의존하지 않습니다. 계층·서비스 경계 검사(`LayerRuleTest`·`ArchitectureTest`)는 서비스 모듈에만 걸리고 gateway는 `CodeRuleTest`만 받습니다(새 서비스는 두 테스트의 서비스 목록에 넣어야 검사됩니다). WebFlux라 서비스의 webmvc와 클래스패스를 섞지 않습니다. | `CodeRuleTest`, E2E |
| 설정 파일은 서비스마다 `<서비스>.yml`·`<서비스>-<프로필>.yml`이고 진입점이 `spring.config.name`을 지정합니다(`system-test`가 서비스들을 한 클래스패스에 올려 `application.yml`이 섞이지 않게 함). | 기동 실패, `OrderRoleTest`, `GatewayEndToEndTest` |
| `core`는 domain·application을 담습니다. domain은 Kotlin·Java와 자기 서비스의 domain에만 의존합니다. application은 domain·application과 Spring의 stereotype·transaction·dao, SLF4J를 사용합니다. | Gradle 컴파일, `LayerRuleTest` |
| `infra`는 자기 서비스의 `core`에 의존합니다. `app`은 자기 서비스의 `core`·`infra`를 조립합니다. presentation과 infra 사이의 직접 참조는 금지합니다. | Gradle 컴파일, `LayerRuleTest` |
| 모듈이 막는 것: `core`의 프레임워크 의존(JPA·Jackson·Kafka·Redis·웹), `app`의 영속성·Redis 라이브러리 의존, `infra`의 웹 의존(`spring-web`이 딸려 오는 `order:infra`·`user:infra`는 MVC·서블릿만 막힙니다). 나머지는 `ArchitectureTest`·`LayerRuleTest`가 막습니다. | Gradle 컴파일, `ArchitectureTest`, `LayerRuleTest` |
| 관측: 서비스 여섯 개가 Actuator·Prometheus로 지표를 냅니다. 관리 포트는 실행 인수 `--management.server.port`로만 켜고 루프백에 바인딩하며(`ManagementLoopbackGuard`가 어긋나면 기동 거절, gateway는 이 바인딩이 보호의 전부) 노출은 `prometheus` 하나입니다. MVC `SecurityConfig`는 `EndpointRequest.to("prometheus")`만 익명 허용합니다. 사용자 정의 지표는 infra의 `MeterBinder`(type 조각 `metrics`)에 두고 application은 Micrometer를 쓰지 않습니다. 테스트 JVM은 관리 포트를 `-1`로 고정합니다(gateway 프로세스는 인수). 점검·SLO·알림은 [모니터링](../../monitoring/README.md)입니다. | `ManagementPortTest`, `ManagementLoopbackGuardTest`, `GatewayManagementEndToEndTest`, `MetricNamesIT`, `BacklogAgeMeterBinderIT`, `promtool test rules` |
| 폴더와 타입의 배치는 [DTO·폴더 배치표](dto.md)를 따릅니다. | `LayerRuleTest`의 모듈·계층 검사, `ArchitectureTest`의 배치 검사, 세부 배치는 리뷰 |
| 입력 포트를 두지 않습니다. HTTP·스케줄러·Kafka 진입점은 구체 Service를 호출합니다. 구현이 하나뿐인 `UseCase` 인터페이스를 서비스마다 늘리지 않으려는 의도입니다. application 포트 인터페이스는 저장소·PG·메시지 발행 등 나가는 경계에만 둡니다. 예외로, 서비스 안 도메인 순환을 끊을 때는 아래 도메인의 `application/port/`에 포트를 두고 위 도메인의 Handler가 구현합니다(의존 역전, 예: `UnpaidAttemptReleasePort`를 `AttemptReleaseHandler`가 구현). 도메인 방향은 reconciliation → cancel → payment → ordering → outbox이고, 공유 타입은 common에 두며 common은 다른 도메인을 의존하지 않습니다(`ArchitectureTest`의 「서비스 안 도메인 방향」이 common과 order 방향을 검사합니다). ordering infra의 `ProductSalesQueryRepository`가 payment 엔티티를 참조하는 것은 방향 밖이지만 검사가 못 봅니다(알려진 한계). 외부 클라이언트 등 어댑터 내부 인터페이스의 필요성은 리뷰에서 판단합니다. | `ArchitectureTest`(서비스 안 도메인 방향, port 폴더는 인터페이스만, Service는 구체 클래스), 나머지는 리뷰 |
| Service 하나는 유스케이스 하나를 맡고 공개 진입점은 `operator fun invoke` 하나입니다. Service·Handler에 다른 Service를 주입하는 대신 공유 조율을 Handler에 둡니다. | `LayerRuleTest`가 정규식으로 `@Service class` 선언의 Service 주입과 `fun invoke` 외의 진입점을 찾습니다. `operator` 여부, `override`·`internal` 진입점, 그 모양이 아닌 선언, 유스케이스 하나라는 책임 범위는 보지 못하니 리뷰가 봅니다. |

`LayerRuleTest`는 읽은 계층이 비어 있거나 해소된 예외가 허용 목록에 남아 있으면 실패합니다. 기존 위반 허용 목록은 줄여 갑니다. 컴파일된 클래스로 보는 실제 타입 의존은 `ArchitectureTest`(ArchUnit)가 검사합니다.

## 트랜잭션과 영속성

| 규칙 | 검사 방법 |
|---|---|
| 단일 DB 작업은 Spring 프록시를 거쳐 호출되는 `@Transactional` 진입점에서 시작합니다. 같은 객체 안에서 메서드를 직접 호출해도 프록시 경계가 생기지 않습니다. | 리뷰, 롤백 통합 테스트 |
| 중간 커밋이 필요한 결제 승인·릴레이는 `TransactionTemplate`으로 의도 기록 또는 임대 → 외부 호출 → 결과 기록을 나눕니다. 외부 호출은 DB 트랜잭션 사이에서 실행합니다. 기본 `REQUIRED`는 바깥 트랜잭션에 참여하므로 흐름 전체를 감싸면 중간 커밋이 사라집니다. 흐름마다 경계 소유자, 전파, 격리 수준 전제, 롤백·재시도 단위를 명시합니다. | PG 호출 전 의도 커밋, 발송 중 DB 작업 종료, 결과 기록 실패 후 재시도를 통합 테스트로 확인합니다. |
| Handler는 호출자의 트랜잭션에 참여하는지 직접 여는지 선언합니다. `OrderExpiryHandler`·`AttemptReleaseHandler`는 호출자 경계에 참여합니다. `PaymentResultHandler`는 결과 반영에 `TransactionTemplate`을 사용합니다. | 리뷰, 롤백 통합 테스트 |
| PG 취소(사용자 취소·보류 주문 승인 취소·대사 망취소)는 명시적 예외입니다. 먼저 취소 의도를 커밋합니다. 다음 트랜잭션에서 주문 행을 다시 잠그고 PG 호출과 결과 반영을 직렬화합니다. `PgCancelHandler`는 최초에 저장한 키·금액·사유로 보내며 최초 전송 시각에서 14일을 넘기면 재전송을 중단합니다. 잠금 밖으로 옮기려면 결제별 진행 상태와 복구 경로를 먼저 마련하고 동시 부분 취소와 PG 성공 후 DB 커밋 실패를 검증합니다. | `CancelOrderServiceIT`, 변경 시 해당 실패 경로의 실DB 테스트와 리뷰 |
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

잠금·이벤트 경계를 바꾸면 같은 행을 만지는 두 흐름을 함께 실행해 결과와 롤백을 확인합니다. 주문 서비스의 대사·만료·보류 취소·사건 정리 배치는 MySQL `GET_LOCK`을 사용합니다. 릴레이는 여러 인스턴스가 임대로 작업을 나눕니다.

## 외부 호출 장애 처리

외부 호출마다 「실패하면 무엇을 하나」를 먼저 정하고, 서킷 브레이커는 그것으로 모자란 곳에만 둡니다. Resilience4j(`resilience4j-spring-boot4`)를 씁니다.

| 호출 | 지금 처리 | 서킷 브레이커 | 열렸을 때 |
|---|---|---|---|
| order → coupon `reserve`(사용자 대기) | HTTP 타임아웃 3초. 타임아웃·5xx는 결과 불명이라 해제 명령을 남김. 429 등 4xx는 처리되지 않은 거절(`Refused`)로 해제 명령 없이 시도를 닫음 | `coupon` | 보내지 않았으므로(`ReserveResult.NotSent`) 해제 명령 없이 시도를 닫고 503. 회복 직후 같은 주문을 다시 준비할 수 있음 |
| order → coupon 명령 발행(confirm·release·restore) | Kafka 발행 타임아웃 3초. 실패는 `PENDING`·시도 +1·백오프, 결과가 없으면 기한 뒤 같은 `commandId`로 재발행 | 두지 않음(Kafka 발행) | — |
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
