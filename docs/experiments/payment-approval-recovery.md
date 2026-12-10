# 응답 유실과 주문 서버 재시작 뒤 승인 복구를 검증

보고서 03편의 재현 기록입니다. 실행일은 2026-12-11(KST), 기준 커밋은 `7b6cd7b2`입니다.

## 재현 조건

모의 PG가 승인만 기록하고 응답을 끊은 뒤, 결제 API가 202를 반환하면 주문 프로세스를 중단합니다. 스케줄러를 끈 두 번째 주문 인스턴스로 `PAYING`과 쿠폰 `RESERVED`를 읽고 첫 인스턴스를 다시 켭니다. 웹훅은 전달하지 않습니다.

## 실행

JDK 25와 Docker를 준비한 뒤 이 브랜치의 저장소 루트에서 실행합니다.

```sh
./gradlew --no-daemon --build-cache --max-workers=1 \
  :services:order:boot:integrationTest --tests '*CardCompanyTimeoutIT' --tests '*PaymentReservationDeadlineIT' \
  :tests:system:e2eTest --tests '*PaymentUnknownEndToEndTest'
```

Gradle 결과 XML은 각 모듈의 `build/test-results/<작업 이름>/`에 생성됩니다.

## 결과

PG 조회로 주문이 `PAID`, 쿠폰이 `USED`가 되고 결제 알림은 한 건만 남습니다. 기존 통합 절차에서는 주문 기한 뒤에 확인된 승인과 그 취소 응답을 잃는 경우도 확인합니다.

- `CardCompanyTimeoutIT` 4건 통과.
- `PaymentReservationDeadlineIT` 7건 통과.
- `PaymentUnknownEndToEndTest` 2건 통과.

## 범위

로컬 모의 PG와 재시작 조건을 사용합니다. 실제 PG 장애 지속 시간, 복구 지연 분포, 승인 처리량은 측정하지 않습니다.

## 추가 검증 코드

- [PaymentUnknownEndToEndTest.kt](../../tests/system/src/test/kotlin/com/commerce/e2e/PaymentUnknownEndToEndTest.kt)
