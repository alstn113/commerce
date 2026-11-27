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

패키지는 `commerce.<서비스>.<계층>`입니다.

```
<서비스>/core/src/main/kotlin/commerce/<서비스>/
  domain/                      도메인 모델·규칙. Spring을 모릅니다
  application/                 Service(유스케이스 하나) · Handler(여러 Service가 함께 쓰는 조율)
  application/port/            밖으로 나가는 인터페이스(저장소·PG·쿠폰 HTTP·발행·잠금)
  application/dto/             Command · Result
  application/exception/       BaseException과 하위 예외
<서비스>/infra/src/main/kotlin/commerce/<서비스>/infra/
  persistence/                 Jdbc 구현(port 구현)
  kafka/ · redis/ · toss/ · coupon/   외부 연동. 폴더 이름은 연동 대상
  <연동>/dto/                   외부와 주고받는 Message · 외부 API Request·Response
<서비스>/app/src/main/kotlin/commerce/<서비스>/
  <서비스>Application.kt
  config/                      @Configuration · @ConfigurationProperties
  presentation/api/            @RestController
  presentation/api/dto/        Request · Response
  presentation/api/exception/  ErrorType · 예외 → 응답 변환
  presentation/scheduler/      @Scheduled
  presentation/consumer/       @KafkaListener
  presentation/consumer/dto/   받는 Message
```

- **`presentation`은 바깥이 우리를 부르는 자리이고, `infra`는 우리가 바깥을 부르는 자리입니다.** 시계(`@Scheduled`)와 큐(`@KafkaListener`)가 부르는 것도 `presentation`입니다. 실제 처리는 `application`이 합니다.
- **들어오는 쪽 포트(port/in, UseCase 인터페이스)는 두지 않습니다.** Service는 구체 클래스이고 presentation이 그대로 주입받습니다. 구현이 하나뿐인 인터페이스는 읽을 곳만 늘립니다.
- **나가는 쪽 포트만 `application/port/`의 인터페이스입니다.** 이름은 하는 일로 짓습니다(`OrderRepository`, `PaymentGateway`, `CouponCommandSender`). 구현은 `infra`에 두고 이름에 기술을 붙입니다(`JdbcOrderRepository`, `TossPaymentAdapter`).

## Service와 Handler

- Service 하나는 유스케이스 하나입니다. 이름은 `동사 + 대상 + Service`(`PlaceOrderService`)이고, 공개 함수는 `operator fun invoke` 하나입니다.
- 여러 Service가 같은 조율을 쓰면 Handler로 뺍니다(`PaymentResultHandler`). Handler는 트랜잭션 경계를 갖지 않고 부르는 Service의 트랜잭션 안에서 돕니다.
- 트랜잭션은 Service의 `@Transactional`이 정합니다. 외부 호출(PG·쿠폰 HTTP)은 잠금을 쥔 트랜잭션 안에서 하지 않습니다.
- 도메인 규칙(상태 전이, 금액 계산, 판정)은 `domain`의 객체가 갖고, Service는 불러서 조립만 합니다.
