# commerce — 장바구니에서 쿠폰 결제·취소까지

주문 서비스와 쿠폰 서비스가 HTTP로만 말하는 작은 커머스입니다. 결제는 토스페이먼츠 승인 API 모양의 가짜 PG입니다.
목적은 "흐름에서 무엇이 실패하고 어떻게 맞추나"를 코드와 테스트로 보는 것입니다. 설명은 `../굿폰-재설계/66-커머스-흐름에서-배운것.md`.

## 실행

```bash
JAVA_HOME=$HOME/Library/Java/JavaVirtualMachines/corretto-17.0.14/Contents/Home ./gradlew test
```

Docker가 켜져 있어야 합니다(Testcontainers MySQL 8.4). 테스트가 쿠폰 서비스를 같은 JVM의 다른 포트에 띄웁니다.

## 어디를 보면 되나

| 파일 | 무엇 |
|---|---|
| `order-service/.../PaymentService.kt` | 결제 사가: prepare → confirm → 대조, 확정 거절 보상 |
| `order-service/.../OrderService.kt` | 장바구니, 주문 생성(재고 조건부 차감), 미결제 만료 배치, 할인 안분 |
| `order-service/.../Outbox.kt` | outbox와 `SKIP LOCKED` 릴레이, 425·5xx 재시도 |
| `order-service/.../CancelService.kt` | 전체·부분 취소, 마지막 수량에서 restore |
| `coupon-service/.../UsageService.kt` | reserve·confirm·release·restore, 명령 기록, 묘비 |
| `coupon-service/.../IssueService.kt` | 선착순 발급(통계 행 잠금, 1인 1장) |
| `order-service/src/test/...` | 실패 경로마다 통합 테스트 |
