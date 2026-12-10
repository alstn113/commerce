# 보상 취소 응답이 유실돼도 한 번만 복원되는지 검증

보고서 05편의 재현 기록입니다. 실행일은 2026-12-11(KST), 기준 커밋은 `7b6cd7b2`입니다.

## 재현 조건

20,000원 주문에 3,000원 쿠폰을 적용하고, 확정 명령의 할인액을 2,999원으로 바꿔 쿠폰 확정 거절을 주입합니다. 주문이 보류된 뒤 모의 PG에서 17,000원 취소를 반영하고 응답을 끊습니다. 보상 작업을 다시 실행합니다.

## 실행

JDK 25와 Docker를 준비한 뒤 이 브랜치의 저장소 루트에서 실행합니다.

```sh
./gradlew --no-daemon --build-cache --max-workers=1 \
  :services:order:boot:integrationTest --tests '*CancelHeldOrdersServiceIT' \
  :tests:system:e2eTest --tests '*CouponCommandDeliveryEndToEndTest' --tests '*CommerceEndToEndTest'
```

Gradle 결과 XML은 각 모듈의 `build/test-results/<작업 이름>/`에 생성됩니다.

## 결과

첫 실행 뒤에는 PG에 취소가 남고 주문은 보류됩니다. 재실행 뒤 취소액은 17,000원으로 유지되고 재고와 쿠폰이 복원되며 주문 취소 이벤트가 한 건만 기록됩니다. 관련 E2E에서 쿠폰 서비스 재가동 뒤 명령 전달도 확인합니다.

- `CancelHeldOrdersServiceIT` 7건 통과.
- `CouponCommandDeliveryEndToEndTest` 1건 통과.
- `CommerceEndToEndTest` 8건 통과.

## 범위

할인액 불일치는 쿠폰 확정 강제 거절을 위한 시험 입력입니다. 실제 고객의 결제 알림과 취소 알림 수신 간격은 측정하지 않습니다.

## 추가 검증 코드

- [CancelHeldOrdersServiceIT.kt](../../services/order/boot/src/integrationTest/kotlin/com/commerce/order/cancel/application/CancelHeldOrdersServiceIT.kt)
