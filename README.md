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

Docker가 켜져 있어야 합니다(Testcontainers MySQL 8.4, Kafka 4.1). 통합 테스트는 `order-service` 모듈에 모여 있고, 세 서비스를 같은 JVM에 각자 포트로 띄웁니다.

## 어디를 보면 되나

| 파일 | 무엇 |
|---|---|
| `order-service/.../PaymentService.kt` | 결제 사가: prepare → confirm → 대조, 확정 거절 보상 |
| `order-service/.../OrderService.kt` | 장바구니, 주문 생성(재고 조건부 차감), 미결제 만료 배치, 할인 안분 |
| `order-service/.../Outbox.kt` | outbox와 `SKIP LOCKED` 릴레이, 425·5xx 재시도 |
| `order-service/.../CancelService.kt` | 전체·부분 취소, 마지막 수량에서 restore |
| `coupon-service/.../UsageService.kt` | reserve·confirm·release·restore, 명령 기록, 묘비 |
| `coupon-service/.../IssueService.kt` | 선착순 발급(통계 행 잠금, 1인 1장) |
| `order-service/.../Events.kt` | 주문 사건 기록과 Kafka 릴레이(주문별 순서) |
| `notification-service/.../NotificationApplication.kt` | 소비자(inbox 중복 제거, DLT), 발송 작업(재시도, DEAD) |
| `load-test/` | k6 측정과 결과 |
| `order-service/src/test/...` | 실패 경로마다 통합 테스트 |
