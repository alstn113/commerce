# 정산 자료 일부가 늦게 도착하는 경우를 재현

보고서 04편의 재현 기록입니다. 실행일은 2026-12-11(KST), 기준 커밋은 `7b6cd7b2`입니다.

## 재현 조건

같은 매출일에 10,000원과 20,000원 거래를 승인하고, 모의 PG의 정산 조회에서 두 번째 행을 일시적으로 제외합니다. 첫 대사를 실행한 뒤 누락 행을 다시 노출하고 자동 대사와 날짜 지정 재대사를 차례로 실행합니다.

## 실행

JDK 25와 Docker를 준비한 뒤 이 브랜치의 저장소 루트에서 실행합니다.

```sh
./gradlew --no-daemon --build-cache --max-workers=1 \
  :services:order:boot:integrationTest --tests '*ReconcileSettlementsServiceIT' --tests '*ReconcileTransactionsServiceIT'
```

Gradle 결과 XML은 각 모듈의 `build/test-results/<작업 이름>/`에 생성됩니다.

## 결과

첫 회차가 두 거래를 확인해 불일치 한 건을 기록하고 그날을 완료 처리합니다. 자동 실행에서는 완료된 날짜를 다시 검사하지 않습니다. 날짜를 지정해 다시 대사하면 거래 두 건을 확인하고 불일치가 0건입니다. 분리 전 작업본에서도 부분 도착 사례를 세 번 반복해 모두 같은 결과를 얻었습니다.

- `ReconcileSettlementsServiceIT` 6건 통과.
- `ReconcileTransactionsServiceIT` 10건 통과.

## 범위

현행 완료 정책의 한계를 재현하는 시험입니다. 실제 PG의 정산 자료 도착 규칙이나 운영 재대사 정책은 검증 범위 밖입니다.

## 추가 검증 코드

- [FaultyTossPayments.kt](../../services/order/boot/src/integrationTest/kotlin/com/commerce/order/FaultyTossPayments.kt)
- [ReconcileSettlementsServiceIT.kt](../../services/order/boot/src/integrationTest/kotlin/com/commerce/order/reconciliation/application/ReconcileSettlementsServiceIT.kt)
