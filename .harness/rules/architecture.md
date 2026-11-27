# 아키텍처

## 세 서비스

```
사용자 ──HTTP──▶ order-service ──HTTP(명령: reserve·confirm·release·restore)──▶ coupon-service
                    │  coupon_outbox(명령) · order_events(사건)                   ▲ Redis(선착순 판정·대기열)
                    │                                                             │ Kafka coupon-issue-requests
                    └──Kafka order-events(사건, 키 = orderId)──▶ notification-service ──▶ 문자·푸시 업체(가짜)
```

| 서비스 | 하는 일 | 저장소 |
|---|---|---|
| order | 상품·장바구니·주문, 결제 사가(prepare → 토스 confirm), 취소, 대사, 쿠폰 명령·사건 릴레이 | MySQL `order_db` |
| coupon | 쿠폰 발급, 사용(reserve·confirm·release·restore)과 명령 기록, 선착순 응모·대기열 | MySQL `coupon_db`, Redis |
| notification | 주문 사건 받기(inbox 중복 제거), 발송(재시도·DEAD) | MySQL `notification_db` |

- **명령은 HTTP, 사건은 Kafka입니다.** 쿠폰 명령은 응답(425·422)이 사가의 다음 단계를 바꾸므로 답을 기다립니다. 결제됨·취소됨 같은 사건은 받는 곳이 여럿일 수 있고 답이 필요 없습니다.
- 명령과 사건은 상태 변경과 같은 트랜잭션에 기록하고(outbox), 릴레이가 임대로 집어 보냅니다.
- 선착순 쿠폰은 Redis Lua가 판정하고, 당첨자만 DB에 접수를 기록한 뒤 Kafka에 넣고 202로 답합니다. 소비자가 DB에서 최종 발급합니다.
- 대사·만료·정리 배치는 MySQL `GET_LOCK`으로 한 인스턴스에서만 돕니다.

## 모듈

서비스마다 `core` `infra` `app` 세 모듈이고, 테스트 전용 `system-test`가 있습니다. 모듈 선언은 `settings.gradle.kts`의 `includeWithFlags`이고, 루트 `build.gradle.kts`가 `projectsWithFlags`로 플래그별 설정을 붙입니다(LINE gradle-scripts 방식).

| 플래그 | 붙는 것 |
|---|---|
| `kotlin` | Kotlin·Spring 플러그인, JDK 25, ktlint, 공통 테스트 의존 |
| `core` | `spring-context`·`spring-tx`·`slf4j`만 |
| `infra` | 자기 서비스 `core`, JDBC, Flyway, Jackson |
| `app` | 자기 서비스 `core`·`infra`, Web MVC, Spring Boot 실행 jar |
| `jpa` | Spring Data JPA, Querydsl(KSP 코드 생성), 엔티티 allopen·no-arg |
| `kafka` · `redis` | Kafka·Redis 스타터 |
| `system-test` | 세 서비스 전부와 Testcontainers |

| 모듈 | 의존하는 것 | 의존하면 안 되는 것 |
|---|---|---|
| `core` | 없음 | `infra`·`app`, JDBC·웹·Kafka·Redis·Jackson |
| `infra` | 자기 `core` | 자기 `app`, 다른 서비스 |
| `app` | 자기 `core`·`infra` | 다른 서비스 |

어긴 import는 컴파일 오류이고, 같은 모듈 안 계층 규칙은 `LayerRuleTest`가 지킵니다.

## 패키지

패키지는 `commerce.<서비스>.<도메인>.<계층>`입니다. 서비스가 작아 도메인이 하나뿐이면 `commerce.<서비스>.<계층>`으로 둡니다(notification).

### 폴더 크기

| 기준 | 값 | 이유 |
|---|---|---|
| 한 폴더의 `.kt` 파일 | 3~15개 | 한 화면(약 15줄)에 목록이 다 보여야 훑을 수 있습니다. heymoa-server는 폴더 215개 중앙값 4개, 상위 10%가 23개 이상인데 그 폴더들이 찾기 어렵습니다 |
| 15개를 넘으면 | 하위 도메인으로 나눕니다 | 기술(`jdbc`, `util`)이 아니라 같이 바뀌는 업무 단위로 나눕니다 |
| 1~2개뿐인 폴더 | 계층 폴더(`presentation/api` 등)만 허용 | 도메인 폴더를 파일 하나 때문에 만들지 않습니다. 비슷한 도메인에 합칩니다 |
| 깊이 | `commerce` 아래 5단계까지 | `commerce.order.payment.application.port`가 가장 깊은 곳입니다 |

### 도메인

| 서비스 | 도메인 |
|---|---|
| order | `product`(상품·재고) · `cart` · `order`(주문·만료) · `payment`(prepare·confirm·포기·웹훅·결과 반영) · `cancel`(전체·부분 취소, PG 취소) · `reconciliation`(결제·거래·정산 대사) · `outbox`(쿠폰 명령·주문 사건 릴레이) · `common`(작업 잠금 등 여러 도메인이 쓰는 것) |
| coupon | `issue`(템플릿·일반 발급) · `usage`(reserve·confirm·release·restore·명령 기록) · `firstcome`(선착순 응모·대기열·발급 소비) · `common` |
| notification | 하나(나누지 않음) |

`common`에는 둘 이상의 도메인이 쓰는 것만 둡니다. 한 도메인만 쓰면 그 도메인으로 옮깁니다.

### 계층 폴더

```
<서비스>/core/src/main/kotlin/commerce/<서비스>/<도메인>/
  domain/                      도메인 모델·규칙. JPA·Spring을 모릅니다
  domain/service/              도메인 서비스(여러 domain 객체가 함께 필요한 규칙)
  domain/event/                도메인 이벤트(과거형 + Event)
  application/                 Service(유스케이스 하나) · Handler(여러 Service가 함께 쓰는 조율)
  application/port/            밖으로 나가는 인터페이스(저장소·PG·쿠폰 HTTP·발행·잠금)
  application/dto/             Command · Query · Result
  application/exception/       그 도메인의 예외(BaseException은 common/application/exception/)
<서비스>/infra/src/main/kotlin/commerce/<서비스>/<도메인>/infra/
  persistence/                 port 구현(XxxPersistenceAdapter)
  persistence/entity/          JPA 엔티티(XxxEntity)
  persistence/repository/      Spring Data(XxxJpaRepository) · Querydsl(XxxQueryRepository)
  kafka/ · redis/ · toss/ · coupon/   외부 연동. 폴더 이름은 연동 대상
  <연동>/dto/                   외부와 주고받는 Message · 외부 API Request·Response
<서비스>/app/src/main/kotlin/commerce/<서비스>/
  <서비스>Application.kt
  config/                      @Configuration · @ConfigurationProperties
<서비스>/app/src/main/kotlin/commerce/<서비스>/<도메인>/
  presentation/api/            @RestController
  presentation/api/dto/        Request · Params · Response
  presentation/api/exception/  common에만: ErrorType · errorTypeOf · ApiExceptionHandler
  presentation/scheduler/      @Scheduled
  presentation/consumer/       @KafkaListener
  presentation/consumer/dto/   받는 Message
  presentation/event/          다른 도메인 이벤트 리스너
```

- **`presentation`은 바깥이 우리를 부르는 자리이고, `infra`는 우리가 바깥을 부르는 자리입니다.** 시계(`@Scheduled`)와 큐(`@KafkaListener`)가 부르는 것도 `presentation`입니다. 실제 처리는 `application`이 합니다.
- **들어오는 쪽 포트(port/in, UseCase 인터페이스)는 두지 않습니다.** Service는 구체 클래스이고 presentation이 그대로 주입받습니다. 구현이 하나뿐인 인터페이스는 읽을 곳만 늘립니다.
- **나가는 쪽 포트만 `application/port/`의 인터페이스입니다.** 이름은 하는 일로 짓습니다(`OrderRepository`, `PaymentGateway`, `CouponCommandSender`). 구현은 `infra`에 두고 이름에 기술을 붙입니다(`JdbcOrderRepository`, `TossPaymentAdapter`).

## Service와 Handler

- Service 하나는 유스케이스 하나입니다. 이름은 `동사 + 대상 + Service`(`PlaceOrderService`)이고, 공개 함수는 `operator fun invoke` 하나입니다.
- 여러 Service가 같은 조율을 쓰면 Handler로 뺍니다(`PaymentResultHandler`). Handler는 트랜잭션 경계를 갖지 않고 부르는 Service의 트랜잭션 안에서 돕니다.
- 트랜잭션은 Service의 `@Transactional`이 정합니다. 외부 호출(PG·쿠폰 HTTP)은 잠금을 쥔 트랜잭션 안에서 하지 않습니다.
- 도메인 규칙(상태 전이, 금액 계산, 판정)은 `domain`의 객체가 갖고, Service는 불러서 조립만 합니다.

## domain과 entity, 도메인 서비스

- **domain 모델과 JPA 엔티티는 다른 클래스입니다.** domain 모델(`Order`, `PaymentAttempt`)은 `domain/`에 두고 JPA·Spring을 모릅니다. 엔티티(`OrderEntity`)는 `infra/persistence/entity/`에 두고, `toDomain()`과 `OrderEntity.from(order)`로 옮깁니다. application은 엔티티를 모르고 port로 domain 모델만 주고받습니다.
- **domain 모델이 자기 규칙을 갖습니다.** 상태 전이(`order.startPaying()`), 금액 계산, 한 객체 안에서 끝나는 판정은 그 객체의 메서드입니다.
- **한 객체가 혼자 정할 수 없는 규칙은 도메인 서비스로 뺍니다.** 여러 domain 객체가 함께 필요한 규칙(주문 품목별 할인 안분, 재고와 반환 수량으로 주문 가능 판정, 쿠폰 사용 확정·해제 판단, 재시도 간격 계산)입니다. 이름은 하는 일로 짓고(`DiscountAllocator`, `StockAvailabilityPolicy`, `UsageTransitionPolicy`) `domain/service/`에 둡니다.
- 도메인 서비스는 상태가 없고 port·저장소·Spring을 모릅니다. 값을 받아 값을 돌려줍니다. 저장소를 읽어야 하면 application Service가 읽어서 넘깁니다.
- application Service에는 「읽고 → domain에 묻고 → 저장하고 → 내보내는」 순서만 남깁니다. Service 안에 `if`로 업무 규칙을 판단하고 있으면 domain 객체나 도메인 서비스로 옮길 자리입니다.

## 도메인 사이는 이벤트로

같은 서비스 안에서도 한 도메인이 다른 도메인의 Service·port를 직접 부르면 둘이 같이 바뀝니다. 나눌 수 있으면 도메인 이벤트로 나눕니다.

- 도메인 이벤트는 일어난 일을 과거형 + `Event`로 이름 짓습니다(`PaymentApprovedEvent`, `OrderCanceledEvent`, `OrderExpiredEvent`). 보내는 도메인의 `domain/event/`에 두고, 필요한 값(ID·금액·시각)만 담습니다. 엔티티나 domain 객체를 통째로 싣지 않습니다.
- application Service가 `ApplicationEventPublisher`로 발행하고, 받는 도메인의 `presentation/event/`의 리스너가 자기 Service를 부릅니다(받는 쪽에서 보면 바깥이 우리를 부르는 자리).
- **같은 트랜잭션에서 함께 성공해야 하면** `@TransactionalEventListener(phase = BEFORE_COMMIT)`(또는 `@EventListener`)입니다. 예: 결제 승인과 그 주문의 쿠폰 확정 명령 outbox 기록, 주문 만료와 재고 복구. 받는 쪽이 실패하면 보낸 쪽도 롤백됩니다.
- **나중에 따로 해도 되면** outbox에 기록하고 릴레이가 보냅니다. `AFTER_COMMIT` 리스너는 서버가 그 사이에 죽으면 잃으므로, 잃으면 안 되는 일에 쓰지 않습니다.
- **서비스 사이도 같은 기준입니다.** 사용자가 응답을 기다리는 호출만 HTTP입니다(쿠폰 `reserve`: 결제창 전에 할인을 확정해야 함, 토스 PG). 나중에 해도 되는 명령은 Kafka 명령 토픽으로 보내고, 받는 서비스가 결과를 사건으로 돌려줍니다(쿠폰 `confirm`·`release`·`restore` → 결과 `CouponUsageConfirmedMessage`·`CouponUsageRejectedMessage` 등). 키를 주문으로 잡아 순서를 지키면 「너무 이름(425) → 재시도」가 필요 없어집니다.
- 명령·사건 토픽 메시지는 보내는 쪽 outbox에 같은 트랜잭션으로 기록하고 릴레이가 보냅니다. 받는 쪽은 메시지 ID로 중복을 거릅니다(inbox).
- 잠금 순서가 정해진 흐름(재고 → 주문 → 결제 시도)은 이벤트로 나눠도 같은 순서로 잠기는지 테스트로 확인합니다. 순서를 지킬 수 없으면 나누지 않고 직접 부릅니다.
