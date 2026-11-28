같이 성공해야 하는 작업은 한 트랜잭션에서 직접 호출하고, 외부 호출과 재시도의 경계는 흐름마다 명시합니다.

# 아키텍처

이 파일은 항상 지킬 규칙입니다. 전송·Kafka는 [architecture-messaging.md](architecture-messaging.md), 빌드 type은 [architecture-build.md](architecture-build.md), 인증·gateway·서버 분리는 [architecture-edge.md](architecture-edge.md)를 봅니다.

## 서비스와 모듈

| 서비스 | 맡는 일 | 현재 영속성 |
|---|---|---|
| order | 상품(원본·상태·버전)·장바구니·주문, 결제·취소·대사, 쿠폰 명령·주문 사건·상품 사건 릴레이, 내부 읽기 API | MySQL `order_db`(JPA + Querydsl) |
| coupon | 쿠폰 발급·사용, 명령 기록, 선착순 응모·대기열 | MySQL `coupon_db`(JPA + Querydsl). 선착순 판정은 Redis Lua |
| notification | 주문 사건 수신, 알림 발송·재시도 | MySQL `notification_db`(JPA + Querydsl) |
| user | 가입·로그인, 액세스 토큰(JWT) 발급, 공개 키(JWKS) 제공 | MySQL `user_db`(JPA). 비밀번호는 BCrypt 해시만 저장 |
| catalog | 상품 검색·인기 순위(읽기 전용). order 데이터는 Kafka와 내부 API로만 받고, 결과는 후보·파생 데이터라 가격·재고·결제는 order(DB)가 판정합니다 | DB 없음. 색인은 OpenSearch(별칭 `products`·`products-visible`), 점수·스냅샷은 랭킹 전용 Redis(`noeviction`) |
| gateway | 바깥 API 라우팅, 가입·로그인·선착순 입장의 요청 제한 | DB 없음. 제한 카운터만 Redis |

| 규칙 | 검사 방법 |
|---|---|
| 서비스는 각자의 DB를 소유하고 다른 서비스와는 HTTP·Kafka로 통신합니다. `system-test`가 서비스를 조립하고 gateway는 bootJar를 별도 프로세스로 띄웁니다(E2E). | Gradle 모듈 설정 검토, 통합 테스트 |
| gateway는 `app` 모듈 하나이고 core·infra·도메인이 없으며 서비스 모듈에 의존하지 않습니다. `LayerRuleTest`·`ArchitectureTest`는 서비스 모듈에만 걸려 gateway는 `CodeRuleTest`만 받습니다(새 서비스는 두 테스트의 서비스 목록에 넣어야 검사됨). WebFlux라 서비스의 webmvc와 클래스패스를 섞지 않습니다. | `CodeRuleTest`, E2E |
| 설정 파일은 서비스마다 `<서비스>.yml`·`<서비스>-<프로필>.yml`이고 진입점이 `spring.config.name`을 지정합니다(`system-test`에서 `application.yml`이 섞이지 않게). | 기동 실패, `OrderRoleTest`, `GatewayEndToEndTest` |
| `core`는 domain·application을 담습니다. domain은 Kotlin·Java와 자기 서비스의 domain에만 의존합니다. application은 domain·application과 Spring의 stereotype·transaction·dao, SLF4J를 씁니다. | Gradle 컴파일, `LayerRuleTest` |
| `infra`는 자기 서비스의 `core`에, `app`은 자기 서비스의 `core`·`infra`에 의존합니다. presentation과 infra는 서로 직접 참조하지 않습니다. | Gradle 컴파일, `LayerRuleTest` |
| 모듈이 막는 것: `core`의 프레임워크 의존(JPA·Jackson·Kafka·Redis·웹), `app`의 영속성·Redis 라이브러리 의존, `infra`의 웹 의존(`order:infra`·`user:infra`는 MVC·서블릿만). 나머지는 `ArchitectureTest`·`LayerRuleTest`가 막습니다. | Gradle 컴파일, `ArchitectureTest`, `LayerRuleTest` |
| 관측: 서비스 여섯 개가 Actuator·Prometheus로 지표를 냅니다. 관리 포트는 실행 인수 `--management.server.port`로만 켜고 루프백에 바인딩하며(어긋나면 `ManagementLoopbackGuard`가 기동 거절) 노출은 `prometheus` 하나입니다. 사용자 정의 지표는 infra의 `MeterBinder`(type 조각 `metrics`)에 두고 application은 Micrometer를 쓰지 않습니다. 점검·SLO·알림은 [모니터링](../../monitoring/README.md)입니다. | `ManagementPortTest`, `ManagementLoopbackGuardTest`, `GatewayManagementEndToEndTest`, `MetricNamesIT`, `BacklogAgeMeterBinderIT`, `promtool test rules` |
| 폴더와 타입의 배치는 [DTO·폴더 배치표](dto.md)를 따릅니다. | `LayerRuleTest`, `ArchitectureTest`, 세부 배치는 리뷰 |
| 입력 포트를 두지 않습니다. HTTP·스케줄러·Kafka 진입점은 구체 Service를 호출합니다. application 포트 인터페이스는 저장소·PG·메시지 발행 등 나가는 경계에만 둡니다. 서비스 안 도메인 순환을 끊을 때만 아래 도메인의 `application/port/`에 포트를 두고 위 도메인의 Handler가 구현합니다(예: `UnpaidAttemptReleasePort`를 `AttemptReleaseHandler`가 구현). 도메인 방향은 reconciliation → cancel → payment → ordering → outbox이고 공유 타입은 common에 둡니다(common은 다른 도메인에 의존하지 않음). ordering infra의 `ProductSalesQueryRepository`가 payment 엔티티를 참조하는 것은 방향 밖이지만 검사가 못 봅니다(알려진 한계). | `ArchitectureTest`(도메인 방향, port 폴더는 인터페이스만, Service는 구체 클래스), 나머지는 리뷰 |
| Service 하나는 유스케이스 하나이고 공개 진입점은 `operator fun invoke` 하나입니다. Service·Handler에 다른 Service를 주입하지 않고 공유 조율은 Handler에 둡니다. | `LayerRuleTest`가 정규식으로 Service 주입과 `invoke` 외의 진입점을 찾습니다. `operator` 여부, `override`·`internal` 진입점, 유스케이스 하나라는 범위는 리뷰 |

`LayerRuleTest`는 읽은 계층이 비어 있거나 해소된 예외가 허용 목록에 남아 있으면 실패하므로 허용 목록은 줄여 갑니다. 컴파일된 클래스의 실제 타입 의존은 `ArchitectureTest`(ArchUnit)가 봅니다.

## 트랜잭션과 영속성

| 규칙 | 검사 방법 |
|---|---|
| 단일 DB 작업은 Spring 프록시를 거쳐 호출되는 `@Transactional` 진입점에서 시작합니다. 같은 객체 안에서 직접 호출하면 프록시를 거치지 않습니다. | 리뷰, 롤백 통합 테스트 |
| 중간 커밋이 필요한 결제 승인·릴레이는 `TransactionTemplate`으로 의도 기록 또는 임대 → 외부 호출 → 결과 기록을 나눕니다. 기본 `REQUIRED`는 바깥 트랜잭션에 참여하므로 흐름 전체를 감싸면 중간 커밋이 사라집니다. 흐름마다 경계 소유자, 전파, 격리 수준 전제, 롤백·재시도 단위를 명시합니다. | PG 호출 전 의도 커밋, 발송 중 DB 작업 종료, 결과 기록 실패 후 재시도를 통합 테스트로 확인 |
| Handler는 호출자의 트랜잭션에 참여하는지 직접 여는지 선언합니다. `OrderExpiryHandler`·`AttemptReleaseHandler`는 호출자 경계에 참여하고 `PaymentResultHandler`는 `TransactionTemplate`을 씁니다. | 리뷰, 롤백 통합 테스트 |
| PG 취소(사용자 취소·보류 주문 승인 취소·대사 망취소)는 명시적 예외입니다. 먼저 취소 의도를 커밋하고, 다음 트랜잭션에서 주문 행을 다시 잠가 PG 호출과 결과 반영을 직렬화합니다. `PgCancelHandler`는 최초에 저장한 키·금액·사유로 보냅니다. PG 취소 요청 시각부터 14일이 넘으면 재전송을 멈춥니다. 잠금 밖으로 옮기려면 결제별 진행 상태와 복구 경로를 먼저 마련하고 동시 부분 취소와 PG 성공 후 DB 커밋 실패를 검증합니다. | `CancelOrderServiceIT`, 변경 시 해당 실패 경로의 실DB 테스트와 리뷰 |
| JPA 어댑터의 클래스 단위 `@Transactional`은 호출자의 트랜잭션에 참여합니다. 무결성 예외를 잡아도 이미 rollback-only일 수 있습니다. 이때 같은 트랜잭션에서 다시 쓰면 커밋 때 `UnexpectedRollbackException`이 납니다. 중복 키 경합은 원자적으로 처리하거나 실패한 경계가 롤백된 뒤 새 트랜잭션에서 재시도합니다. | 중복 삽입 경합·재시도 통합 테스트, 리뷰 |
| 도메인 모델에 자기 상태의 규칙을 둡니다. 여러 값이 필요한 할인 안분·사용 판정은 상태와 외부 의존이 없는 도메인 서비스에 두고, application이 값을 조회해 전달하며 순서를 조율합니다. | 단위 테스트, `LayerRuleTest`, 리뷰 |
| 경합의 승자를 가리는 상태 전이와 재고 차감은 포트의 조건부 UPDATE나 비관 잠금으로 처리하고 application은 갱신 성공 여부를 분기합니다. `startPaying`·`expire`처럼 경쟁하는 전이를 단순 조회 후 저장으로 바꾸면 승자 보장이 깨집니다. | 실DB 경합 테스트로 승자 수와 패자의 부수 효과 확인 |
| 도메인 모델과 JPA 엔티티는 분리하고 어댑터 안에서 `toDomain()`·`from(...)`으로 변환하며 도메인 변경은 포트 호출로 저장합니다. 일반 저장은 Spring Data JPA, 동적 쿼리는 Querydsl, `SKIP LOCKED`·`GET_LOCK` 등 MySQL 기능은 네이티브 쿼리입니다. Flyway가 스키마를 관리하고 JPA는 `ddl-auto: validate`로 검증합니다. | `LayerRuleTest`, DB 통합 테스트, 리뷰 |
| Flyway가 스키마를 관리합니다(서비스마다 `V1__init.sql` 하나, 배포 전이라 처음 모양을 직접 고칩니다). 이름은 사람이 읽고 쓰는 대로 정합니다. 테이블은 복수형 snake_case, 컬럼은 엔티티 속성의 snake_case와 같게 둡니다(`@Column(name=…)`으로 어긋나게 하지 않음). 금액은 `*_amount`, 시각은 `*_at`, 개수는 `*_count`입니다. 인덱스는 `idx_<테이블>_<컬럼들>`, 유일 키는 `uk_<테이블>_<컬럼들>`, 전문 검색은 `ft_<테이블>_<컬럼>`, 검사 제약은 `chk_<테이블>_<무엇>`입니다. 외래 키는 두지 않고(잠금 순서) 금액·재고 범위와 키 필수 조건은 `CHECK`, 중복은 `UNIQUE`로 DB가 지킵니다. | `CodeRuleTest`(마이그레이션의 인덱스·제약 이름), 리뷰 |
| 목록 읽기용 주문 행 컬럼(`representative_name`·`item_count`·`canceled_unit_count`·`canceled_amount`)은 주문 생성(`insert`)과 취소 경로(`cancelUnits`)에서만 쓰고, `GET /orders`의 `findPage`는 이 컬럼과 기존 금액·상태만 읽어 줄·수량 크기와 무관합니다. 후보 id 쿼리와 행 읽기 두 SQL은 `REPEATABLE_READ` 읽기 전용 트랜잭션 하나에서 같은 스냅샷을 읽고 둘 다 `user_id`를 겁니다. 카운터는 취소 수량 행과 같은 트랜잭션·같은 주문 행 잠금 안에서만 올리고, 갱신 건수가 입력 수와 다르거나 주문 행을 못 올리면 예외로 함께 롤백합니다. 거래·정산 대사의 기간별 취소 금액은 계속 `order_units.canceled_at`을 씁니다. | `ListOrdersServiceIT`(스냅샷), `CancelOrderServiceIT`, `OrderCancelUnitsIT`, `OrderListExplainIT` |
| 같은 행의 관리 엔티티 변경과 벌크·JDBC 갱신은 한 작업에서 섞지 않습니다. 섞으면 변경을 먼저 `flush`하고 갱신 뒤 `clear` 후 재조회하거나 `refresh`합니다. 갱신 전 스냅샷만 필요하면 값으로 먼저 변환하고 기존 엔티티를 다시 쓰지 않으며, 신규 행의 중복 충돌을 바로 드러내야 하면 `persist` 후 `flush`합니다. | 쓴 뒤 다시 읽는 통합 테스트, 중복 삽입 경합 테스트, 리뷰 |

## 도메인 이벤트와 잠금 순서

재고 복구와 outbox 기록처럼 같이 성공해야 하는 작업은 호출 순서와 잠금 순서가 보이는 직접 호출이 기본입니다. 이벤트를 쓰려면 실행 시점과 트랜잭션 참여를 명시합니다(동기 `@EventListener`는 발행 시점, `BEFORE_COMMIT`은 활성 트랜잭션이 보장되는 발행점의 커밋 직전). 전달 유실을 허용할 수 없는 후속 작업은 같은 트랜잭션에 outbox를 기록합니다. application에서 `ApplicationEventPublisher`를 쓰려면 먼저 `LayerRuleTest`의 application 허용 타입에 넣어야 합니다.

아래 화살표는 현재 코드의 잠금·쓰기 순서입니다(잠금 없는 조회는 생략).

| 흐름 | 현재 잠금·쓰기 순서 | 검사 방법 |
|---|---|---|
| `PlaceOrderService` | 사용자 장바구니 행 → 기존 PENDING 주문 행 → 재고 판정(잠금 없는 읽기) → 복구·차감 대상 상품 행을 ID 순으로 잠금 → **잠금 직후 상품 이름·가격을 한 번에 읽어 품목 확정** → 새 주문·품목 삽입(대표 이름·줄 수·품목 이름 포함) → 이전 주문 만료(대체) → 재고 조건부 차감(실패하면 새 주문과 대체를 함께 롤백). 장바구니 행이 같은 사용자의 요청을 직렬화합니다. 잠금 전에 읽은 이름과 잠금 뒤에 읽은 가격을 섞으면 관리자의 이름·가격 동시 변경과 경합할 때 한 주문에 옛 이름과 새 가격이 남습니다. 기존 PENDING 주문은 후보 id를 `FORCE INDEX (idx_orders_user_id_status)`로 잠금 없이 읽은 뒤 `FORCE INDEX (PRIMARY)`로 PK 오름차순에 잠그고 소유자·상태를 다시 확인합니다. 상태 인덱스에서 바로 `FOR UPDATE`를 걸면 보조 인덱스 → PK 순서로 잡아, 주문 PK를 먼저 잠그고 상태 인덱스를 고치는 승인 시작과 같은 사용자끼리 교착합니다. 옵티마이저가 `idx_orders_status_pay_deadline`을 고르면 모든 사용자의 PENDING 행을 잠그므로 후보 조회도 인덱스를 고정합니다. | `PlaceOrderServiceIT`(다른 사용자·같은 사용자의 승인 시작과 동시 실행, 이름·가격 동시 변경 경합), `OrderListExplainIT`(후보 조회 계획), SQL·격리 설정 리뷰 |
| `OrderExpiryHandler` | 주문 조건부 전이 → 상품 재고 복구(ID 순) → 주문 사건 기록 → 결제 시도 조건부 갱신 → 쿠폰 해제 outbox 기록. 주문 대체 흐름에서는 주문·상품 잠금을 앞 단계에서 확보합니다. | 만료와 승인 시작의 실DB 경합 테스트, 롤백 리뷰 |
| `ConfirmPaymentService`·`PaymentResultHandler` | 승인 시작: 주문 → 결제 시도 → 수량별 할인 갱신. 승인 결과: 주문 → 결제 시도 → 상태·쿠폰 outbox·주문 사건 기록 → 장바구니 갱신. 거절 결과: 주문을 PENDING으로 되돌리고 시도 해제와 사건을 기록. | `ConfirmPaymentServiceIT`, 주문 생성과 결제 반영의 동시 실행 |
| `CancelOrderService` | 첫 트랜잭션: 주문 → PG 취소 의도 기록. 둘째: 주문 재잠금 → 활성 수량 다시 선정 → 취소 기록 조회·PG 호출·완료 기록 → 수량 행 취소와 주문의 취소 카운터(`canceled_unit_count`·`canceled_amount`) 증가를 한 호출로 → 상품 재고 복구(ID 순) → 마지막 수량이면 결제 시도·쿠폰 복원 outbox 갱신 → 주문 사건 기록. 카운터는 DB에 커밋된 취소 수량 행만 세므로 PG 성공 뒤 DB가 롤백되면 함께 롤백됩니다. | `CancelOrderServiceIT`(부분·전체·환불액 0 수량·PG 성공 뒤 DB 롤백과 재시도·같은 주문 동시 취소) |
| `CancelHeldOrdersService` | 첫 트랜잭션: 보류 주문 → PG 취소 의도 기록. 둘째: 주문 재잠금 → PG 취소 → 남은 활성 수량의 재고 복구(ID 순) → 수량 행 취소와 카운터 증가 → 주문 CANCELED 전이 → 결제 시도 해제·쿠폰 해제 outbox → 주문 사건 기록. 만료·대체(`OrderExpiryHandler`)는 수량 행을 취소하지 않으므로 카운터를 0으로 둡니다. | `CancelHeldOrdersServiceIT` |

잠금·이벤트 경계를 바꾸면 같은 행을 만지는 두 흐름을 함께 실행해 결과와 롤백을 확인합니다. 주문 서비스의 대사·만료·보류 취소·사건 정리 배치는 MySQL `GET_LOCK`을 쓰고, 릴레이는 여러 인스턴스가 임대로 작업을 나눕니다.

## 외부 호출 장애 처리

외부 호출마다 「실패하면 무엇을 하나」를 먼저 정하고, 서킷 브레이커는 그것으로 모자란 곳에만 둡니다(Resilience4j `resilience4j-spring-boot4`).

| 호출 | 지금 처리 | 서킷 브레이커 | 열렸을 때 |
|---|---|---|---|
| order → coupon `reserve`(사용자 대기) | HTTP 타임아웃 3초. 타임아웃·5xx는 결과 불명이라 해제 명령을 남기고, 429 등 4xx는 처리되지 않은 거절(`Refused`)이라 해제 명령 없이 시도를 닫음 | `coupon` | 보내지 않았으므로(`ReserveResult.NotSent`) 해제 명령 없이 시도를 닫고 503 |
| order → coupon 명령 발행 | Kafka 발행 타임아웃 3초. 실패는 `PENDING`·시도 +1·백오프, 결과가 없으면 기한 뒤 같은 `commandId`로 재발행 | 없음 | — |
| order → 토스페이먼츠 confirm | `PAYING`을 커밋한 뒤 호출. 타임아웃은 결과 불명이라 대사가 마무리 | `tosspayments` | 보내지 않았으므로 503(`PG_UNAVAILABLE`). 대사가 건드리지 않은 시도만 `READY`·주문 `PENDING`으로 되돌리고, 자동 재시도는 하지 않음 |
| order → 토스페이먼츠 취소 | 저장한 키·금액·사유로 재시도 | `tosspayments` | `PgUnavailableException`으로 트랜잭션을 되돌려 다음 회차로(사용자 요청은 503). 14일 재전송 창은 의도 기록 시각부터 세므로 막힌 채 14일이 지나면 사람 확인으로 넘어감 |
| notification → 문자·푸시 업체 | 실패마다 시도 +1, 5번이면 DEAD | `message-vendor` | 보내지 않고 시도도 올리지 않고 `PENDING`으로 미룸(업체 장애가 알림을 DEAD로 만들지 않게) |
| Redis · Kafka 발행 | 짧은 타임아웃과 503, outbox·재발행 배치 | 없음 | — |

- 설정: `COUNT_BASED` 10회, 최소 5회, 실패율 50%, 열림 30초, 반열림 3회. 실패로 세는 것은 5xx·타임아웃·연결 실패·429이고 업무 거절(4xx)은 성공으로 셉니다(`CouponFailurePredicate`·`TossPaymentsFailurePredicate`·`MessageSendFailedException`). `register-health-indicator: false`라 서킷이 열려도 서버는 계속 동작합니다.
- 브레이커는 infra 어댑터(`CouponAdapter`·`TossPaymentsAdapter`·`MessageVendorAdapter`) 안에서 `CircuitBreakerRegistry`로 감싸고, `CallNotPermittedException`은 port의 결과나 예외(`ReserveResult.NotSent`·`PgUnavailableException`·`MessageVendorUnavailableException`)로 번역합니다. 차단은 「보내지 않음」이라 결과 불명·발송 실패와 구분하고, application은 Resilience4j를 모릅니다.
- `Retry`·격벽·TimeLimiter는 두지 않습니다. 재시도는 outbox 릴레이·대사·재발행 배치가 맡고 결제 승인은 자동 재시도하지 않으며, 타임아웃은 HTTP 클라이언트와 브레이커로 충분합니다.
- 브레이커마다 열림 → 빠른 실패 → 반열림 복구를 통합 테스트로 확인합니다(반열림은 레지스트리로 전환, 테스트마다 레지스트리 초기화).
