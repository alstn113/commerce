같이 성공해야 하는 작업은 한 트랜잭션에서 직접 호출하고, 외부 호출과 재시도의 경계는 흐름마다 명시합니다.

# 아키텍처

이 파일은 항상 지킬 규칙입니다. 전송·Kafka는 [architecture-messaging.md](architecture-messaging.md), 빌드 구성은 [architecture-build.md](architecture-build.md), 인증·gateway·서버 분리는 [architecture-edge.md](architecture-edge.md)를 봅니다.

## 서비스와 모듈

| 서비스 | 맡는 일 | 현재 영속성 |
|---|---|---|
| order | 상품(이름·옵션 축·상태·대표가·버전)·SKU(구매 단위, 재고·가격 원본)·장바구니·주문서(checkout)·주문, 결제·취소·대사, 쿠폰 명령·주문 사건·상품 사건 릴레이, 내부 읽기 API | MySQL `order_db`(JPA + Querydsl) |
| coupon | 쿠폰 발급·사용, 명령 기록, 선착순 응모·대기열 | MySQL `coupon_db`(JPA + Querydsl). 선착순 판정은 Redis Lua |
| notification | 주문 사건 수신, 알림 발송·재시도 | MySQL `notification_db`(JPA + Querydsl) |
| user | 가입·로그인, 액세스 토큰(JWT) 발급, 공개 키(JWKS) 제공 | MySQL `user_db`(JPA). 비밀번호는 BCrypt 해시만 저장 |
| catalog | 상품 검색·인기 순위(읽기 전용). order 데이터는 Kafka와 내부 API로만 받고, 결과는 후보·파생 데이터라 가격·재고·결제는 order(DB)가 판정합니다 | DB 없음. 색인은 OpenSearch(별칭 `products`·`products-visible`), 점수·스냅샷은 랭킹 전용 Redis(`noeviction`) |
| display | 전시 지면(기획전)·구좌·편성의 편집(ADMIN)과 고객 조회. 상품 이름·가격·판매 상태는 order의 내부 읽기 API로 조립해 캐시하고, 노출 판정은 쓰기 DB의 지면 머리가 합니다 | MySQL `display_db`(JPA, 조회는 `JdbcClient`), 전시 전용 Redis(`allkeys-lru`, 카드 캐시) |
| gateway | 바깥 API 라우팅, 가입·로그인·선착순 입장·주문 쓰기의 요청 제한 | DB 없음. 제한 카운터만 Redis |

| 규칙 | 검사 방법 |
|---|---|
| 서비스는 각자의 DB를 소유하고 다른 서비스와는 HTTP·Kafka로 통신합니다. `tests/system`의 E2E는 모든 서비스의 bootJar를 별도 프로세스로 띄웁니다. | Gradle 모듈 설정 검토, 통합 테스트 |
| gateway는 `app` 모듈 하나이고 core·infra·도메인이 없으며 서비스 모듈에 의존하지 않습니다. `ArchitectureTest`의 계층·서비스 경계 규칙은 서비스 모듈에만 걸려(새 서비스는 서비스 목록에 넣어야 검사됨) gateway는 이름·파일 규칙(`ArchitectureTest`)과 `CodeRuleTest`만 받습니다. WebFlux라 서비스의 webmvc와 클래스패스를 섞지 않습니다. | `ArchitectureTest`(이름·파일), `CodeRuleTest`, E2E |
| 설정 파일은 서비스마다 `services/<서비스>/app/src/main/resources/`의 표준 이름 `application.yml`·`application-<프로필>.yml`이고 Flyway 스크립트는 `<서비스>/infra/src/main/resources/db/migration/`에 둡니다(서비스마다 jar가 따로라 이름을 지정하지 않음, 서비스 시험은 자기 모듈 클래스패스만 읽음). DB 계정은 기본 설정에 두지 않고 환경변수(`SPRING_DATASOURCE_USERNAME`·`_PASSWORD`)로 받으며, `application-local.yml`만 `<서비스>_DB_USERNAME`·`<서비스>_DB_PASSWORD`(기본 `root`)를 둡니다. | 기동 실패, `OrderRoleTest`, `ApiDocsExposureTest`, E2E |
| `core`는 domain·application을 담습니다. domain은 Kotlin·Java와 자기 서비스의 domain에만 의존합니다. application은 domain·application과 Spring의 stereotype·transaction·dao, Resilience4j `Bulkhead`(동시 실행 상한), SLF4J를 씁니다. | Gradle 컴파일, `ArchitectureTest`(domain·application이 쓸 수 있는 패키지) |
| `infra`는 자기 서비스의 `core`에, `app`은 자기 서비스의 `core`·`infra`에 의존합니다. presentation과 infra는 서로 직접 참조하지 않습니다(`app`을 진입점 `boot`와 presentation `app`으로 더 쪼개 컴파일에서 끊지 않은 이유와 쪼갤 조건은 [ADR 0011](../../docs/adr/0011-keep-core-infra-app-with-archunit.md)). 개발용 컨트롤러가 가짜 PG를 조종할 때도 infra 클래스가 아니라 core의 `DevPaymentGatewayControl`로 받습니다. | Gradle 컴파일, `ArchitectureTest`(계층 방향) |
| 모듈이 막는 것: `core`의 프레임워크 의존(JPA·Jackson·Kafka·Redis·웹), `app`의 영속성·Redis 라이브러리 의존, `infra`의 웹 의존(`order:infra`·`user:infra`는 MVC·서블릿만). 나머지는 `ArchitectureTest`가 막습니다. | Gradle 컴파일, `ArchitectureTest` |
| 관측: 서비스 일곱 개가 Actuator·Prometheus로 지표를 냅니다. 관리 포트는 실행 인수 `--management.server.port`로만 켜고(기본 `-1`), 접근 기본값 `none`에 노출은 `prometheus` 하나입니다. 바인딩 주소는 `local` 프로필이 `127.0.0.1`로 좁히고, 운영은 관리 포트가 수집기의 보안 그룹에서만 닿게 막습니다(앱이 검사하지 않음). 사용자 정의 지표는 infra의 `MeterBinder`(type 조각 `metrics`)에 두고 application은 Micrometer를 쓰지 않습니다. 점검·알림은 [모니터링](../../infra/monitoring/README.md)이고 SLO 정의와 오류 예산 정책은 [07-slo](../../docs/architecture/07-slo.md)입니다. | `ManagementConfigTest`, `ManagementPortEndToEndTest`, `GatewayManagementTest`, `MetricNamesIT`, `DisplayMetricNamesIT`, `BacklogAgeMeterBinderIT`, `promtool test rules` |
| 폴더와 타입의 배치는 [DTO·폴더 배치표](dto.md)를 따릅니다. | `ArchitectureTest`(계층 방향·모듈 배치), 세부 배치는 리뷰 |
| 들어오는 쪽 인터페이스를 두지 않습니다. HTTP·스케줄러·Kafka 진입점은 구체 Service를 호출합니다. application의 인터페이스는 저장소·PG·메시지 발행 등 나가는 경계에만 두고 `application/` 바로 아래에 둡니다(`port` 패키지와 `XxxPort` 이름은 쓰지 않음). 서비스 안 도메인 순환을 끊을 때만 아래 도메인의 `application/`에 인터페이스를 두고 위 도메인의 Handler가 구현합니다(예: `UnpaidAttemptReleaser`를 `AttemptReleaseHandler`가 구현). 도메인 방향은 reconciliation → cancel → checkout → payment → ordering → outbox이고 공유 타입은 common에 둡니다(common은 다른 도메인에 의존하지 않음). ordering infra의 `ProductSalesQueryRepository`가 payment 엔티티를 참조하는 것은 방향 밖이지만 검사가 못 봅니다(알려진 한계). | `ArchitectureTest`(도메인 방향, `port` 패키지·`Port` 접미어 금지, Service는 구체 클래스), 나머지는 리뷰 |
| Service 하나는 유스케이스 하나이고 공개 진입점은 `operator fun invoke` 하나입니다. Service·Handler에 다른 Service를 주입하지 않고 공유 조율은 Handler에 둡니다. | `ArchitectureTest`가 바이트코드로 `@Service`·`@Component`의 Service 주입과 `@Service`의 `invoke` 외 공개 메서드(`override`·`internal`·공개 프로퍼티 포함)를 찾습니다. `operator` 여부와 유스케이스 하나라는 범위는 리뷰 |

계층 방향은 컴파일된 클래스의 실제 타입 의존을 `ArchitectureTest`(ArchUnit)가 봅니다. 모든 규칙(서비스 안 도메인 순환 포함)은 알려진 위반이 0이라 동결 없이 엄격하게 확인하고, 새 위반은 저장소 줄로 숨기지 않고 바로 실패합니다.

## 책임과 확장점

- 현재 요구에 맞춰 책임을 나눕니다. 새 계층이 맡는 업무 규칙, 트랜잭션, 데이터 변환이나 외부 의존성이 무엇인지 호출 경로에서 확인합니다. 같은 인자를 넘길 뿐인 내부 계층은 유스케이스에 합칠 수 있는지 먼저 검토합니다. 외부 의존성을 격리하는 포트는 구현체가 하나여도 경계로서 가치가 있습니다.
- 기능 수가 적어도 정합성과 장애 복구에 필요한 경계는 드러냅니다. 주문은 재고·결제 상태의 소유권을 지키고, 검색·전시는 각각의 읽기 모델과 부하 한도를 관리합니다. 새 관리자 유스케이스는 관리용 조회·권한을 명확히 두고 상품·SKU의 상태 변경 규칙을 재사용합니다.
- 트랜잭션, 재시도, 락을 추가할 때는 Spring과 현재 의존성으로 해결할 수 있는지 먼저 확인합니다. 외부 호출의 종류와 실패 의미가 다르면 각 흐름에서 커밋·재시도 여부를 읽을 수 있게 둡니다.

## 트랜잭션과 영속성

| 규칙 | 검사 방법 |
|---|---|
| 단일 DB 작업은 Spring 프록시를 거쳐 호출되는 `@Transactional` 진입점에서 시작합니다. 같은 객체 안에서 직접 호출하면 프록시를 거치지 않습니다. | 리뷰, 롤백 통합 테스트 |
| 중간 커밋이 필요한 결제 승인·릴레이는 `TransactionTemplate`으로 의도 기록 또는 임대 → 외부 호출 → 결과 기록을 나눕니다. 기본 `REQUIRED`는 바깥 트랜잭션에 참여하므로 흐름 전체를 감싸면 중간 커밋이 사라집니다. 흐름마다 경계 소유자, 전파, 격리 수준 전제, 롤백·재시도 단위를 명시합니다. | PG 호출 전 의도 커밋, 발송 중 DB 작업 종료, 결과 기록 실패 후 재시도를 통합 테스트로 확인 |
| Handler는 호출자의 트랜잭션에 참여하는지 직접 여는지 선언합니다. `OrderExpiryHandler`·`AttemptReleaseHandler`는 호출자 경계에 참여하고(`CheckoutOrderHandler`·`OrderPlacementHandler`는 `Propagation.MANDATORY`로 호출자 경계 없이 못 부르게 막음) `PaymentResultHandler`·`PaymentPreparationHandler`는 `TransactionTemplate`을 씁니다. `ProductReadLimitHandler`는 동시 실행 상한을 확인한 뒤 읽기 전용 `REPEATABLE_READ` 트랜잭션을 직접 열어(거절된 요청은 커넥션을 쓰지 않음) 후보 선정부터 응답 조립까지 한 스냅샷을 읽고, 상품 상세(`GetProductService`)는 같은 격리의 `@Transactional(readOnly = true)`로 상품 행과 SKU 목록을 한 번씩만 읽어 재고 합·품절을 그 목록에서 계산합니다. | 리뷰, 롤백 통합 테스트, `ProductReadSnapshotIT`, `ProductReadLimitHandlerTest` |
| PG 취소(사용자 취소·보류 주문 승인 취소·대사 망취소)는 명시적 예외입니다. 먼저 취소 의도를 커밋하고, 다음 트랜잭션에서 주문 행을 다시 잠가 PG 호출과 결과 반영을 직렬화합니다. `PgCancelHandler`는 최초에 저장한 키·금액·사유로 보냅니다. PG 취소 요청 시각부터 14일이 넘으면 재전송을 멈춥니다. 둘째 트랜잭션이 PG 호출 전에 계획한 수량 행이 빠진 것을 알면, 의도 기록 중 이번 호출만 기록했고 끝나지 않은 행(`record_count = 1`)을 지우고 커밋한 뒤 409를 냅니다. 보내지 않은 기록이 14일 가드에 걸리지 않게 하려는 것입니다. 다른 호출이 다시 기록한 행은 PG에 보냈는지 알 수 없어 남깁니다. 잠금 밖으로 옮기려면 결제별 진행 상태와 복구 경로를 먼저 마련하고 동시 부분 취소와 PG 성공 후 DB 커밋 실패를 검증합니다. | `CancelOrderServiceIT`, 변경 시 해당 실패 경로의 실DB 테스트와 리뷰 |
| JPA 어댑터의 클래스 단위 `@Transactional`은 호출자의 트랜잭션에 참여합니다. 무결성 예외를 잡아도 이미 rollback-only일 수 있습니다. 이때 같은 트랜잭션에서 다시 쓰면 커밋 때 `UnexpectedRollbackException`이 납니다. 중복 키 경합은 원자적으로 처리하거나 실패한 경계가 롤백된 뒤 새 트랜잭션에서 재시도합니다. | 중복 삽입 경합·재시도 통합 테스트, 리뷰 |
| 도메인 모델에 자기 상태의 규칙을 둡니다. 여러 값이 필요한 할인 안분·사용 판정은 상태와 외부 의존이 없는 도메인 서비스에 두고, application이 값을 조회해 전달하며 순서를 조율합니다. | 단위 테스트, `ArchitectureTest`(domain이 쓸 수 있는 패키지), 리뷰 |
| 경합의 승자를 가리는 상태 전이와 재고 차감은 Repository의 조건부 UPDATE나 비관 잠금으로 처리하고 application은 갱신 성공 여부를 분기합니다. `startPaying`·`expire`처럼 경쟁하는 전이를 단순 조회 후 저장으로 바꾸면 승자 보장이 깨집니다. | 실DB 경합 테스트로 승자 수와 패자의 부수 효과 확인 |
| 도메인 모델과 JPA 엔티티는 분리하고 어댑터 안에서 `toDomain()`·`from(...)`으로 변환하며 도메인 변경은 Repository 호출로 저장합니다. 일반 저장은 Spring Data JPA, 동적 쿼리는 Querydsl, `SKIP LOCKED` 등 MySQL 기능은 네이티브 쿼리입니다. Flyway가 스키마를 관리하고 JPA는 `ddl-auto: validate`로 검증합니다. | `ArchitectureTest`(엔티티 위치), DB 통합 테스트, 리뷰 |
| Flyway가 스키마를 관리합니다(서비스마다 `V1__init.sql` 하나, 배포 전이라 처음 모양을 직접 고칩니다). 이름은 사람이 읽고 쓰는 대로 정합니다. 테이블은 복수형 snake_case(ShedLock이 정한 `shedlock` 테이블만 라이브러리 모양 그대로), 컬럼은 엔티티 속성의 snake_case와 같게 둡니다(`@Column(name=…)`으로 어긋나게 하지 않음). 금액은 `*_amount`, 시각은 `*_at`, 개수는 `*_count`입니다(`skus.price_amount`, 상품의 대표가 `products.representative_amount`). 이름에 숫자를 넣지 않습니다(Hibernate가 `option1Value`를 `option1value`로 바꿔 속성의 snake_case와 어긋나므로 `first_option_value`). 인덱스는 `idx_<테이블>_<컬럼들>`, 유일 키는 `uk_<테이블>_<컬럼들>`, 전문 검색은 `ft_<테이블>_<컬럼>`, 검사 제약은 `chk_<테이블>_<무엇>`입니다. 외래 키는 두지 않고(잠금 순서) 금액·재고 범위와 키 필수 조건은 `CHECK`, 중복은 `UNIQUE`로 DB가 지킵니다. | `CodeRuleTest`(마이그레이션의 인덱스·제약 이름), 리뷰 |
| 목록 읽기용 주문 행 컬럼(`representative_name`·`item_count`·`canceled_unit_count`·`canceled_amount`)은 주문 생성(`insert`)과 취소 경로(`cancelUnits`)에서만 쓰고, `GET /api/v1/orders`의 `findPage`는 이 컬럼과 기존 금액·상태만 읽어 줄·수량 크기와 무관합니다. 후보 id 쿼리와 행 읽기 두 SQL은 `REPEATABLE_READ` 읽기 전용 트랜잭션 하나에서 같은 스냅샷을 읽고 둘 다 `user_id`를 겁니다. 카운터는 취소 수량 행과 같은 트랜잭션·같은 주문 행 잠금 안에서만 올리고, 갱신 건수가 입력 수와 다르거나 주문 행을 못 올리면 예외로 함께 롤백합니다. 거래·정산 대사의 기간별 취소 금액은 계속 `order_units.canceled_at`을 씁니다. | `ListOrdersServiceIT`(스냅샷), `CancelOrderServiceIT`, `OrderCancelUnitsIT`, `OrderListExplainIT` |
| 구매 단위는 SKU입니다. 재고·가격·판매 가능 판정은 `skus`가 갖고 상품은 이름·카테고리·옵션 축 이름·판매 상태·대표가(`representative_amount`, 판매중 SKU 최저가, 관리자 트랜잭션에서 계산)만 가집니다. 상품 판매 상태는 `skus.product_status`에 같은 트랜잭션으로 복제하고(쓰기 경로는 `ProductChangeHandler` 하나) 주문은 SKU 행 하나로 판매 가능 여부와 재고를 판정합니다(`UPDATE … WHERE status = 'ON_SALE' AND product_status = 'ON_SALE' AND stock >= ?`). SKU 행은 모든 경로가 `FORCE INDEX (PRIMARY)` `id IN (…) ORDER BY id FOR UPDATE`로 오름차순 잠그고, 잠근 행은 엔티티가 아니라 잠근 뒤 읽은 값으로 씁니다. 재고 갱신(주문·취소·만료)은 사건·`version`을 만들지 않습니다. | `SkuLockPlanIT`, `ManageSkuIT`(복제 일치), `ProductUpdateSourceTest`, `/dev/consistency`의 `productStatusMismatch` |
| 같은 행의 관리 엔티티 변경과 벌크·JDBC 갱신은 한 작업에서 섞지 않습니다. 섞으면 변경을 먼저 `flush`하고 갱신 뒤 `clear` 후 재조회하거나 `refresh`합니다. 갱신 전 스냅샷만 필요하면 값으로 먼저 변환하고 기존 엔티티를 다시 쓰지 않으며, 신규 행의 중복 충돌을 바로 드러내야 하면 `persist` 후 `flush`합니다. | 쓴 뒤 다시 읽는 통합 테스트, 중복 삽입 경합 테스트, 리뷰 |

## 도메인 이벤트와 잠금 순서

재고 복구와 outbox 기록처럼 같이 성공해야 하는 작업은 호출 순서와 잠금 순서가 보이는 직접 호출이 기본입니다. 이벤트를 쓰려면 실행 시점과 트랜잭션 참여를 명시합니다(동기 `@EventListener`는 발행 시점, `BEFORE_COMMIT`은 활성 트랜잭션이 보장되는 발행점의 커밋 직전). 전달 유실을 허용할 수 없는 후속 작업은 같은 트랜잭션에 outbox를 기록합니다. application에서 `ApplicationEventPublisher`를 쓰려면 먼저 `ArchitectureTest`의 application 허용 패키지에 넣어야 합니다.

아래 화살표는 현재 코드의 잠금·쓰기 순서입니다(잠금 없는 조회는 생략).

| 흐름 | 현재 잠금·쓰기 순서 | 검사 방법 |
|---|---|---|
| `PlaceCheckoutOrderService`(결제하기) | tx1(`TransactionTemplate` 안에서 `CheckoutOrderHandler`가 주문서를 잠그고 `OrderPlacementHandler`(ordering)가 주문을 만듦): **주문서 `checkouts` 행 `FOR UPDATE`**(소유자 조건, 같은 주문서의 결제하기를 직렬화하고 `ORDERED`면 아래를 건너뛰고 만든 주문을 그대로 돌려줌) → 만료·기대 금액 대조 → 사용자 `carts` 행(없으면 삽입, 같은 사용자의 주문 생성을 직렬화) → 기존 PENDING 주문(후보 id를 상태 인덱스로 일반 조회한 뒤 `FORCE INDEX (PRIMARY)`로 PK 오름차순 잠금, 소유자·상태 재확인) → SKU 상태·재고 사전 확인(주문서에 얼린 줄·수량, 잠금 없는 읽기, 실패하면 SKU를 안 잠금) → 새 줄과 대체 대상 전체의 SKU 합집합을 `id IN (…) ORDER BY id FOR UPDATE`로 PK 오름차순 잠금(돌려준 값으로 상태·재고 재검증) → **잠금 뒤 상품 이름·옵션 축 이름 읽기, 가격은 잠근 SKU 값으로 품목 확정하고 주문서에 얼린 단가와 하나라도 다르면 `CHECKOUT_PRICE_CHANGED`로 롤백** → 새 주문·품목 삽입(`orders.checkout_id` 유일 키, 대표 이름·줄 수·옵션 요약 포함) → 이전 주문 만료(대체) → SKU 조건부 차감(sku_id 순) → 주문서 `OPEN → ORDERED` 조건부 UPDATE. tx1이 커밋된 뒤 `PaymentPreparationHandler`가 결제를 준비합니다(주문 잠금 → 시도 → 쿠폰 reserve는 트랜잭션 밖 → 시도 `READY`). 주문서 행은 다른 흐름이 잠그지 않고(주문서 쿠폰 고르기는 조건부 UPDATE 한 문장, 정리 배치는 만료 하루 뒤 행만 지움) 항상 첫 잠금이라 순서가 엇갈리지 않습니다. 장바구니 줄은 이제 잠그지 않습니다(주문서가 줄·수량 한도를 만들 때 이미 검사했고 결제 승인 때 `GREATEST(quantity - n, 0)`로 빼므로 줄이 바뀌어도 안전). 주문 행을 장바구니 줄보다 먼저 잡아 승인 결과(주문 → 장바구니)와 같은 순서입니다. 승인 시작은 주문 PK를 먼저 잠그고 상태 인덱스를 고치므로 보조 인덱스에서 바로 `FOR UPDATE`를 걸면 같은 사용자끼리 교착합니다. `PENDING`은 승인 거절·전송 실패 복귀로 한 사용자에게 여러 건일 수 있어 잠금 집합은 새 줄 SKU ∪ 대체 대상 전체의 복구 SKU이고, 복귀 때 새 `PENDING`이 있어도 그대로 둡니다. 잠금 전에 읽은 이름과 잠금 뒤에 읽은 가격을 섞으면 관리자의 이름·가격 동시 변경과 경합할 때 한 주문에 옛 이름과 새 가격이 남습니다(관리자는 이름만 바꿀 때도 상품의 모든 SKU를 잠가 주문과 직렬화. 지금은 가격이 얼린 값과 다르면 주문 자체를 거절하므로 이름만 바뀐 경우만 새 이름으로 확정). 멱등: 주문서 id가 멱등키라 같은 요청을 다시 받으면 새 주문 없이 같은 `orderId`를 돌려주고 결제 준비는 이미 `READY`인 같은 쿠폰의 시도를 재사용합니다. | `PlaceCheckoutOrderIT`(같은 사용자·다른 사용자의 승인 시작과 동시 실행, PENDING 여러 건 대체, 판매 불가 줄 전체 거절, 잠금 대기 중 가격 변경 거절), `CheckoutOrderApiTest`(같은 주문서의 재요청·동시 요청·`orders.checkout_id` 유일 키), `CheckoutOrderHandlerTest`·`OrderPlacementHandlerTest`, `SkuAdminRaceIT`, `SkuLockPlanIT`(잠금 SQL의 `PRIMARY` range·filesort 없음), `CartLimitIT` |
| `OrderExpiryHandler` | 주문 조건부 전이 → SKU 재고 복구(sku_id 순, 영향 행 1이 아니면 롤백) → 주문 사건 기록 → 결제 시도 조건부 갱신 → 쿠폰 해제 outbox 기록. 주문 대체 흐름에서는 주문·SKU 잠금을 앞 단계에서 확보합니다. | 만료와 승인 시작의 실DB 경합 테스트, `SkuRestockIT`, 롤백 리뷰 |
| `ConfirmPaymentService`·`PaymentResultHandler` | 승인 시작: 주문 → 결제 시도 → 수량별 할인 갱신. 승인 결과: 주문 → 결제 시도 → 상태·쿠폰 outbox·주문 사건 기록 → 장바구니 줄 `GREATEST(quantity - n, 0)` 차감과 0인 줄 삭제(sku_id 순, `carts` 행은 안 잡음. 결제 대기 중 지웠다 다시 담은 줄도 현재 줄에서 빠지고 줄이 없으면 아무것도 안 함). 거절 결과: 주문을 PENDING으로 되돌리고 시도 해제와 사건을 기록. | `ConfirmPaymentServiceIT`, `SkuRestockIT`, `SkuAdminRaceIT`(같은 사용자의 승인과 새 주문) |
| `CancelOrderService` | 첫 트랜잭션: 주문 → 같은 `Idempotency-Key`의 요청 기록 조회(`order_cancel_requests`, 유일 키 `(order_id, idempotency_key)`. 본문 지문이 다르면 409 `IDEMPOTENCY_KEY_REUSED`, 끝난 기록이면 저장한 환불액을 그대로 돌려주고 끝나지 않았으면 저장한 수량 행으로 둘째로 이어감. 이 조회는 주문 행을 잠근 뒤라 같은 키의 동시 요청도 하나씩 지나감) → 없으면 수량 행 선택 → PG 취소 의도 기록 → 고른 수량 행 ID와 지문을 요청 기록에 남김. 둘째: 주문 재잠금 → 요청 기록이 그 사이에 끝났으면 그 환불액을 돌려줌 → 계획한 수량 행이 모두 아직 활성인지 확인(하나라도 다른 취소가 먼저 가져갔으면 PG를 부르기 전에 409 `ORDER_NOT_CANCELABLE`) → 취소 기록 조회·PG 호출·완료 기록 → 수량 행 취소와 주문의 취소 카운터(`canceled_unit_count`·`canceled_amount`) 증가를 한 호출로 → **고른 수량 행의 `sku_id`별 재고 복구(sku_id 순)**, 사건 `items`는 같은 행을 `product_id`로 따로 합산 → 마지막 수량이면 결제 시도·쿠폰 복원 outbox 갱신 → 주문 사건 기록. 요청 기록의 환불액은 수량 행 취소와 같은 트랜잭션에서 적습니다. 카운터는 DB에 커밋된 취소 수량 행만 세므로 PG 성공 뒤 DB가 롤백되면 함께 롤백됩니다. | `CancelOrderServiceIT`(부분·전체·환불액 0 수량·PG 성공 뒤 DB 롤백과 재시도·같은 주문 동시 취소·계획한 수량 행 일부를 다른 취소가 먼저 가져간 경합·같은 키 재요청과 동시 요청·같은 키 다른 본문), `CancelControllerApiTest`(키 없음·길이 오류 400, 409), `SkuRestockIT`(빨강 M 취소가 파랑 M을 안 올림) |
| `CancelHeldOrdersService` | 첫 트랜잭션: 보류 주문 → PG 취소 의도 기록. 둘째: 주문 재잠금 → PG 취소 → 남은 활성 수량의 SKU 재고 복구(sku_id 순) → 수량 행 취소와 카운터 증가 → 주문 CANCELED 전이 → 결제 시도 해제·쿠폰 해제 outbox → 주문 사건 기록. 만료·대체(`OrderExpiryHandler`)는 수량 행을 취소하지 않으므로 카운터를 0으로 둡니다. | `CancelHeldOrdersServiceIT` |
| `ProductChangeHandler`(관리자 변경) | 상품 행 `FOR UPDATE` → 그 상품의 SKU id 목록(잠금 없는 읽기) → 모든 SKU 행(삭제 포함) `id IN (…) ORDER BY id FOR UPDATE` → SKU·상품 UPDATE(상품 상태는 모든 SKU 행의 `product_status`에 복제, 대표가 재계산, 실변경이면 `version` + 1) → 상품 사건 기록. 상품 행은 관리자 경로만 잡고 항상 SKU보다 먼저입니다. `WHERE product_id = ? FOR UPDATE`는 UK(옵션 값) 순서로 잠그므로 쓰지 않습니다. | `ManageSkuIT`, `SkuAdminRaceIT`(판매 중지 대 마지막 재고 주문 양방향·PK 순과 옵션 순이 반대인 데이터), `SkuLockPlanIT` |
| 장바구니 쓰기(`AddCartItemService`·`ChangeCartItemQuantityService`) | SKU 존재·판매 상태 확인(잠금 없는 읽기, 404 `SKU_NOT_FOUND` → 409 `SKU_UNAVAILABLE`) → 줄당 수량 100 상한(`carts` 잠금 앞, 409 `CART_LIMIT_EXCEEDED`) → 사용자 `carts` 행 → 변경 뒤 줄 목록으로 줄 50·전체 300 검사 → 줄 갱신. `PUT` 0 이하와 `DELETE`는 판매 상태를 보지 않고 그 줄 행만 잡습니다. | `CartLimitIT`(두 요청의 51줄·301개 경합 포함) |

잠금·이벤트 경계를 바꾸면 같은 행을 만지는 두 흐름을 함께 실행해 결과와 롤백을 확인합니다. 주문 서비스의 대사·만료·보류 취소·사건 정리·주문서 정리(`order-job:purge-checkouts`, 만료 하루 뒤 주문서와 품목) 배치와 쿠폰의 입장·재발행·명령 기록 정리, 알림의 정리 배치는 ShedLock(JDBC `shedlock` 테이블을 `KeepAliveLockProvider`로 감싸 실행 중에는 `lockAtMostFor`의 절반마다 잠금을 연장하므로 배치가 `lockAtMostFor`보다 오래 돌아도 다른 인스턴스가 시작하지 못하고, `@SchedulerLock`의 `lockAtMostFor`는 노드가 죽었을 때 잠금이 풀리는 시간이라 30초 이상이어야 하고(`KeepAliveLockProvider`가 30초 미만이면 예외) 주기에 맞춰 짧게 둡니다: 10초 주기 배치는 1분, 10분 주기 대사는 10분, 매시간 정리는 30분 이하(`SchedulerLockAnnotationTest`가 10초 주기 배치의 1분 상한을 확인) — `SchedulerLockIT`·`SchedulerLockAnnotationTest`)을 쓰고, 릴레이와 알림 발송은 여러 인스턴스가 행·임대로 작업을 나눕니다. 인스턴스마다 돌아야 하는 로컬 캐시 예열(display)은 잠금 대상이 아닙니다. 새 상시 배치는 모두 api·worker 2대 이상과 롤링 배포 중 겹침을 전제로 잠금이나 임대를 둡니다.

## 외부 호출 장애 처리

외부 호출마다 「실패하면 무엇을 하나」를 먼저 정하고, 서킷 브레이커는 그것으로 모자란 곳에만 둡니다(Resilience4j `resilience4j-spring-boot4`).

| 호출 | 지금 처리 | 서킷 브레이커 | 열렸을 때 |
|---|---|---|---|
| order → coupon `reserve`(사용자 대기) | HTTP 타임아웃 3초. 타임아웃·5xx는 결과 불명이라 해제 명령을 남기고, 429 등 4xx는 처리되지 않은 거절(`Refused`)이라 해제 명령 없이 시도를 닫음 | `coupon` | 보내지 않았으므로(`ReserveResult.NotSent`) 해제 명령 없이 시도를 닫고 503 |
| order → coupon 할인 계산(`GET /internal/v1/coupons/discounts`, 주문서 만들기·쿠폰 고르기·조회, 사용자 대기) | HTTP 연결 1초·읽기 1초(reserve와 같은 RestClient 설정에서 읽기만 짧게)에 동시 호출 상한 20(`commerce.coupon-discount.concurrency`, 격벽 `coupon-discounts`, 서킷 바깥이라 거절은 실패로 세지 않음). 쿠폰을 잡지 않는 읽기라 실패하거나 상한이 차면 주문서는 `couponsAvailable=false`로 쿠폰 없이 나가고(결제 금액은 총액, 이미 고른 쿠폰의 저장된 할인은 유지) 쿠폰을 고르는 요청만 503 `COUPON_UNAVAILABLE`. 4xx·5xx·타임아웃은 모두 「계산할 수 없음」으로 번역 | `coupon`(reserve와 같은 브레이커, 5xx·429·타임아웃이 함께 셈) | 보내지 않고 같은 방식으로 쿠폰 없이 주문서를 줌 |
| order → coupon 명령 발행 | Kafka 발행 타임아웃 3초. 실패는 `PENDING`·시도 +1·백오프, 결과가 없으면 기한 뒤 같은 `commandId`로 재발행 | 없음 | — |
| order → 토스페이먼츠 confirm | `PAYING`을 커밋한 뒤 호출. 타임아웃은 결과 불명이라 대사가 마무리 | `tosspayments` | 보내지 않았으므로 503(`PG_UNAVAILABLE`). 대사가 건드리지 않은 시도만 `READY`·주문 `PENDING`으로 되돌리고, 자동 재시도는 하지 않음 |
| order → 토스페이먼츠 취소 | 저장한 키·금액·사유로 재시도 | `tosspayments` | `PgUnavailableException`으로 트랜잭션을 되돌려 다음 회차로(사용자 요청은 503). 14일 재전송 창은 의도 기록 시각부터 세므로 막힌 채 14일이 지나면 사람 확인으로 넘어감 |
| notification → 회원 주소 조회·거래 메일 업체 | 회원 조회의 일시 장애와 SES 429는 백오프하며 기본 5회까지 시도합니다. 영구 거절은 DEAD, SES 접수가 불명확하면 UNKNOWN으로 보류합니다 | `message-vendor` | 보내지 않고 시도도 올리지 않고 `PENDING`으로 미룸(업체 장애가 알림을 DEAD로 만들지 않게) |
| display → order 전시 상품 조회(`/internal/v1/display/products`) | 연결 300ms·읽기 700ms, 재시도 없음. 조립은 인스턴스당 전용 스레드 하나가 100개씩 순차로 부르고 청크 하나라도 실패하면 값을 저장하지 않음. 실패하면 그 지면 5초·워커 전체 2초 동안 부르지 않고 카드 제공 기한(120초) 안에서 낡은 카드를 씀 | `order-display` | 보내지 않고(`ProductSourceUnavailableException`) 같은 방식으로 낡은 카드를 쓰다 기한이 지나면 503 |
| Redis · Kafka 발행 | 짧은 타임아웃과 503, outbox·재발행 배치 | 없음 | — |

- 설정: `COUNT_BASED` 10회, 최소 5회, 실패율 50%, 열림 30초, 반열림 3회. 실패로 세는 것은 5xx·타임아웃·연결 실패·429이고 업무 거절(4xx)은 성공으로 셉니다(`CouponFailurePredicate`·`TossPaymentsFailurePredicate`·`MessageSendFailedException`). `register-health-indicator: false`라 서킷이 열려도 서버는 계속 동작합니다.
- 브레이커는 infra 어댑터(`CouponAdapter`·`TossPaymentsAdapter`·`MessageVendorAdapter`) 안에서 `CircuitBreakerRegistry`로 감싸고, `CallNotPermittedException`은 port의 결과나 예외(`ReserveResult.NotSent`·`PgUnavailableException`·`MessageVendorUnavailableException`)로 번역합니다. 차단은 「보내지 않음」이라 결과 불명·발송 실패와 구분하고, application은 서킷 브레이커를 모릅니다.
- `Retry`·TimeLimiter는 두지 않습니다. 재시도는 outbox 릴레이·대사·재발행 배치가 맡고 결제 승인은 자동 재시도하지 않으며, 타임아웃은 HTTP 클라이언트와 브레이커로 충분합니다.
- 동시 실행 상한(격벽)은 `Semaphore`를 직접 쓰지 않고 Resilience4j `Bulkhead`로 두며 `maxWaitDuration`은 0이라 기다리지 않고 바로 거절합니다. 상한은 서비스 설정 값이고 거절은 기존 예외로 번역합니다: order `ProductReadLimitHandler`·`ProductSalesLimitHandler`(core, 종류마다 하나. `ProductReadBusyException`·`ProductSalesBusyException`)와 `CouponAdapter`(infra, 할인 계산만, 서킷 바깥. 가득 차면 `DiscountCalculation.Unavailable`로 번역해 서킷이 열린 때와 같게 처리), catalog `GuardedOrderCall`·`OrderAdapter`(서킷 바깥. `ProductSourceUnavailableException`·`OrderUnavailableException`), display `LocalCachedExhibitionHeadAdapter`(아는 지면·처음 보는 지면 칸). 격벽은 앱이 가진 `BulkheadRegistry`에 이름을 붙여 만들어 Micrometer가 `resilience4j_bulkhead_available_concurrent_calls`·`resilience4j_bulkhead_max_allowed_concurrent_calls`(`name` 태그)로 냅니다. core는 순수 자바인 `resilience4j-bulkhead`만 쓰고 레지스트리는 주입받습니다. 할인 계산 상한 20은 Tomcat 기본 200 스레드의 10%입니다(호출 하나가 연결 1초+읽기 1초까지 요청 스레드를 쥐므로 쿠폰이 느려져도 90%는 장바구니·결제·웹훅 몫으로 남고, 가상 스레드로 바꿔도 이 값이 나가는 호출의 유일한 상한). 정상일 때 호출이 수십 ms라 인스턴스당 수백 rps를 소화하고, DB 커넥션은 쥐지 않아 Hikari 풀(20)과 합산하지 않습니다.
- 브레이커마다 열림 → 빠른 실패 → 반열림 복구를 통합 테스트로 확인합니다(반열림은 레지스트리로 전환, 테스트마다 레지스트리 초기화).
