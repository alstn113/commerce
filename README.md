# commerce — 장바구니에서 쿠폰 결제·취소까지

주문·쿠폰·알림 세 서비스로 된 작은 커머스입니다. 결제는 토스페이먼츠 승인 API 모양의 가짜 PG입니다.

```
사용자 ──HTTP──▶ order-service ──HTTP(명령: reserve·confirm·release·restore)──▶ coupon-service
                    │  outbox(명령) · order_events(사건)       각자 DB
                    └──Kafka order-events(사건, 키 = orderId)──▶ notification-service ──▶ 문자·푸시 업체(가짜)
```

- **명령은 HTTP, 사건은 Kafka.** 쿠폰 명령은 응답(425·422)이 사가를 바꾸므로 답을 기다립니다. 결제됨·취소됨 같은 사건은 받는 곳이 여럿일 수 있고 답이 필요 없습니다.
- 둘 다 상태 변경과 같은 트랜잭션에 기록하고(outbox), 릴레이가 "집기(임대) → 보내기 → 기록"으로 보냅니다.
목적은 "흐름에서 무엇이 실패하고 어떻게 맞추나"를 코드와 테스트로 보는 것입니다. 설명은 `../굿폰-재설계/66-커머스-흐름에서-배운것.md`.

## 실행

```bash
JAVA_HOME=$HOME/Library/Java/JavaVirtualMachines/corretto-17.0.14/Contents/Home ./gradlew test
```

Docker가 켜져 있어야 합니다(Testcontainers MySQL 8.4, Kafka 4.1). 단위 테스트는 각 모듈에, 세 서비스를 같은 JVM에 각자 포트로 띄우는 통합·API·인수·경계 규칙 테스트는 `system-test`에 있습니다.

## 모듈

```
order/        core(domain+application) · infra(JDBC·토스·쿠폰 HTTP·Kafka) · app(presentation+조립, order-service.jar)
coupon/       core · infra(JDBC) · app(coupon-service.jar)
notification/ core · infra(JDBC·가짜 업체) · app(Kafka 소비자, notification-service.jar)
system-test/  통합·API·인수 테스트, LayerRuleTest
```

- core는 Spring의 context·tx(·dao)만 의존합니다. JDBC·웹·Kafka·Jackson이나 infra를 참조하면 **컴파일 오류**입니다.
- 서비스끼리는 서로의 모듈을 의존하지 않습니다(HTTP·Kafka로만). 서버를 나눌 때 `order/*`만 떼어 가면 됩니다.

## 어디를 보면 되나

| 파일 | 무엇 |
|---|---|
| `order/core/.../application/PreparePaymentService.kt`, `ConfirmPaymentService.kt` | 결제 사가: prepare → confirm(금액 대조, PENDING→PAYING) |
| `order/core/.../application/PaymentResultHandler.kt`, `ReconcilePaymentsService.kt` | PG 결론 반영(요청·대조 배치·웹훅 어디서 와도 한 번) |
| `order/core/.../application/RelayCouponCommandsService.kt`, `RelayOrderEventsService.kt` | 쿠폰 명령·사건 릴레이(임대, 425·5xx 재시도, 주문별 순서) |
| `order/core/.../application/CancelOrderService.kt`, `PgCancelHandler.kt` | 전체·부분 취소(기록 커밋 → 다시 잠그고 토스 취소·반영), 마지막 수량에서 restore |
| `order/core/.../domain/Order.kt` | 상태 전이 표, PaymentOutcome·CouponReply, 할인 안분 |
| `order/infra/.../toss/TossPaymentAdapter.kt` | 토스 오류 코드·조회 상태 → 승인/최종 실패/결과 불명 |
| `order/infra/.../coupon/HttpCouponAdapter.kt` | 쿠폰 HTTP 상태 → 완료/나중에 다시/거절 |
| `coupon/core/.../application/ReserveCouponService.kt` 외 `*UsageService.kt` | reserve·confirm·release·restore, 명령 기록, 묘비 |
| `coupon/core/.../domain/Usage.kt` | 확정·해제·복원 판단(UsageRules) |
| `coupon/core/.../application/IssueServices.kt` | 선착순 발급(통계 행 잠금, 1인 1장) |
| `notification/core/.../application/ReceiveOrderEventService.kt`, `DispatchNotificationsService.kt` | 받기(inbox 중복 제거)·발송(재시도, DEAD, 묶음 임대 안에서만) |
| `notification/app/.../NotificationApplication.kt` | Kafka 오류 처리기·DLT |
| `system-test/...` | 통합·API·인수 테스트, 경계 규칙(LayerRuleTest) |

대사·만료·재조회·정리 배치는 MySQL `GET_LOCK`으로 인스턴스 중 한 대만 돕니다(`MySqlJobLock`). 릴레이는 임대로 나눠 집어 모두 돕니다.

E2E는 `./gradlew e2eTest`(주문 서버 2대·쿠폰·알림을 스케줄러를 켠 채 띄워 HTTP로만 확인, `check`에 포함). `./gradlew test`는 E2E를 뺍니다.

파일은 서비스·저장소 하나에 하나입니다(포트는 영역별 `*Ports.kt`). 사용자 ID는 게이트웨이가 넣는 `X-User-Id` 헤더에서만 받습니다.
| `load-test/` | k6 측정과 결과 |
