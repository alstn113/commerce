# commerce — 장바구니에서 쿠폰 결제·취소까지

주문·쿠폰·알림·사용자 네 서비스와 앞문 gateway로 된 작은 커머스입니다. 결제는 토스페이먼츠 승인 API 모양의 가짜 PG입니다.

```
클라이언트 ──▶ gateway(8000: 라우팅, Redis 요청 제한, /internal 미노출)
                ├─▶ user-service ──JWT(RS256, JWKS 공개)
                ├─▶ order-service ──HTTP reserve──▶ coupon-service
                │      outbox ──Kafka coupon-usage-commands──▶ coupon-service ──coupon-usage-results──▶ order
                │      order_events(사건)       각자 DB
                ├─▶ coupon-service
                └─▶ notification-service ◀──Kafka order-events(사건, 키 = orderId)── order-service
```

- 쿠폰 `reserve`는 동기 HTTP입니다. `confirm`·`release`·`restore`는 outbox 릴레이가 Kafka 명령(`coupon-usage-commands`)으로 보내고 쿠폰이 결과 사건(`coupon-usage-results`)으로 답합니다. 결과가 없으면 같은 명령을 다시 보내고 확정 전에 온 `restore`는 `RETRY` 결과로 미룹니다. 주문 사건도 Kafka로 보냅니다. [전송 계약](.harness/rules/architecture-messaging.md#현재-전송-계약)

목적은 "흐름에서 무엇이 실패하고 어떻게 맞추나"를 코드와 테스트로 보는 것입니다. 설명은 `../굿폰-재설계/66-커머스-흐름에서-배운것.md`.

## 실행

```bash
./gradlew spotlessCheck detekt test e2eTest   # JDK 25 툴체인
```

Docker가 켜져 있어야 합니다(Testcontainers MySQL 8.4, Kafka 4.1, Redis 7.4). 단위 테스트는 각 모듈에, 네 서비스를 같은 JVM에 각자 포트로 띄우는 통합·API·인수·경계 규칙 테스트는 `system-test`에 있습니다.

## 모듈

```
order/        core(domain+application) · infra(JDBC·토스·쿠폰 HTTP·Kafka, JPA 전환 중) · app(presentation+조립, order-service.jar)
coupon/       core · infra(JPA·Querydsl·Kafka·Redis) · app(coupon-service.jar)
notification/ core · infra(JPA·Querydsl·가짜 업체) · app(Kafka 소비자, notification-service.jar)
user/         core · infra(JPA·BCrypt·JWT 서명) · app(가입·로그인·JWKS, user-service.jar, 포트 8083)
gateway/      app(Spring Cloud Gateway WebFlux: 바깥 API 라우팅·Redis 요청 제한, gateway-service.jar, 포트 8000)
system-test/  통합·API·인수 테스트, LayerRuleTest
```

order와 coupon은 같은 jar를 역할별로 띄울 수 있습니다. 기본은 전부 켜짐(`all`)이고, `commerce.role`이 `api`면 HTTP만, `worker`면 스케줄러·Kafka 소비자만 뜹니다.

```bash
java -jar order-service.jar --commerce.role=api
java -jar order-service.jar --commerce.role=worker --server.port=8090
java -jar coupon-service.jar --commerce.role=api
java -jar coupon-service.jar --commerce.role=worker --server.port=8091
java -jar gateway-service.jar   # 업스트림은 spring.cloud.discovery.client.simple.instances.<서비스>[n].uri
```

같은 호스트에서 api와 worker를 함께 띄우면 포트가 겹치므로 worker에 `--server.port`를 따로 줍니다. gateway의 업스트림 주소와 order의 `commerce.coupon-base-url`은 api 인스턴스만 가리킵니다. 외부에는 gateway(8000)만 열고 서비스 포트는 사설 네트워크에 둡니다.

- 모듈 구성은 각 모듈 `gradle.properties`의 `type=`(LINE build-recipe-plugin), 의존성 좌표는 `gradle/libs.versions.toml`에 있습니다([빌드 type](.harness/rules/architecture-build.md#빌드-type)).
- core에는 Spring context·tx와 SLF4J가 있습니다. 모듈과 계층 경계는 [아키텍처 규칙](.harness/rules/architecture.md#서비스와-모듈)을 따릅니다.
- 서비스끼리는 서로의 모듈을 의존하지 않습니다(HTTP·Kafka로만). 서버를 나눌 때 `order/*`만 떼어 가면 됩니다.

## 어디를 보면 되나

| 파일 | 무엇 |
|---|---|
| `order/core/.../payment/application/PreparePaymentService.kt`, `ConfirmPaymentService.kt` | 결제 사가의 준비·승인(금액 대조, PENDING → PAYING) |
| `order/core/.../payment/application/PaymentResultHandler.kt`, `order/core/.../reconciliation/application/ReconcilePaymentsService.kt` | PG 결과 반영과 대사 |
| `order/core/.../payment/application/RelayCouponCommandsService.kt`, `outbox/application/RelayOrderEventsService.kt` | 쿠폰 명령의 Kafka 발행(결과 기한·재발행)과 주문 사건의 주문별 Kafka 발행 |
| `order/core/.../cancel/application/CancelOrderService.kt`, `PgCancelHandler.kt` | 취소 의도 커밋, 주문 잠금 아래 PG 취소와 결과 반영, 마지막 수량에서 restore |
| `order/core/.../ordering/domain/Order.kt`, `order/core/.../payment/domain/service/DiscountAllocator.kt` | 주문 상태 판정과 할인 안분 |
| `order/infra/.../payment/infra/tosspayments/TossPaymentsAdapter.kt` | 토스 오류 코드·조회 상태를 승인·최종 실패·결과 불명으로 변환 |
| `order/infra/.../outbox/infra/coupon/CouponAdapter.kt` | 쿠폰 `reserve` HTTP 상태를 예약·거절·결과 불명으로 변환 |
| `order/core/.../payment/application/ReceiveCouponReplyService.kt`, `order/app/.../payment/presentation/consumer/CouponReplyListener.kt` | 쿠폰 결과를 outbox 행에 조건부로 반영하고 후속 처리(해제 완료·보상 사건·보류) |
| `coupon/app/.../usage/presentation/consumer/UsageCommandListener.kt` | 서명 검증 → 확정·해제·복원 Service → 결과 발행 → ack |
| `coupon/core/.../usage/application/ReserveCouponService.kt` 외 `*UsageService.kt` | reserve·confirm·release·restore, 명령 기록, 묘비 |
| `coupon/core/.../usage/domain/CouponUsage.kt`, `UsageStatus.kt` | 사용 기록과 상태 값. 확정·해제·복원 판단은 위 `*UsageService.kt`가 직접 합니다 |
| `coupon/core/.../firstcome/application/EnterFirstComeService.kt`, `IssueFirstComeService.kt` | 선착순 접수와 최종 발급(한도 조건부 증가, 1인 1장) |
| `notification/core/.../application/ReceiveOrderEventService.kt`, `DispatchNotificationsService.kt` | inbox 중복 제거와 임대 기반 발송·재시도 |
| `notification/app/.../config/KafkaConsumerConfig.kt` | Kafka 오류 처리기·DLT |
| `system-test/...` | 통합·API·인수 테스트, 경계 규칙(LayerRuleTest) |
| `load-test/` | k6 측정과 결과 |

주문 서비스의 대사·만료·보류 취소·사건 정리 배치는 MySQL `GET_LOCK`으로 한 인스턴스에서 실행합니다. 릴레이는 여러 인스턴스가 임대로 작업을 나눕니다.

E2E는 `./gradlew e2eTest`(gateway bootJar를 별도 프로세스로 띄우고 주문 서버 2대·쿠폰·알림·사용자를 스케줄러를 켠 채 띄워 가입 → 로그인 → 주문 → 결제 → 쿠폰 → 알림을 gateway 앞문으로 HTTP만 써서 확인, 429와 `/internal` 차단도 확인, `check`에 포함). `./gradlew test`는 E2E를 뺍니다.

포트 인터페이스는 타입마다 파일을 둡니다. [코드 작성 규칙](.harness/rules/code-style.md)

사용자 API는 user 서비스가 발급한 `Authorization: Bearer <JWT>`의 `sub`를 사용자 ID로 씁니다. `X-User-Id` 헤더는 읽지 않습니다. 서비스 사이 경로(`/internal/**`)는 서비스 토큰으로 막고 gateway가 라우팅하지 않습니다. PG 웹훅은 토큰 없이 받습니다. [인증](.harness/rules/architecture-edge.md#인증)
