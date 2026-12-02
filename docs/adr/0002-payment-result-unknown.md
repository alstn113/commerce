---
status: accepted
date: 2026-11-26
---

# 0002. 승인 응답을 잃으면 쿠폰과 재고를 유지하고 결제 결과를 대사합니다

PG에서 카드 승인을 마친 뒤 응답만 끊길 수 있습니다. 이때 주문을 실패로 처리하면 고객에게는 돈이 청구되지만 쿠폰과 재고는 풀립니다. 그래서 승인 여부를 확인할 때까지 결제 시도를 `UNKNOWN`으로 두고, 쿠폰 예약과 재고 차감을 유지합니다.

## 승인과 복구

| 언제 | order가 하는 일 |
|---|---|
| 승인 요청을 보낼 때 | 주문과 결제 시도를 잠그고 `PAYING`으로 커밋한 뒤 트랜잭션 밖에서 PG를 호출합니다. PG 주문 ID와 승인 멱등키에는 같은 `attemptId`를 사용합니다. |
| 응답을 받았을 때 | 승인은 `APPROVED`, 최종 거절은 `DECLINED`로 처리합니다. 타임아웃이나 판정할 수 없는 응답이면 시도를 `UNKNOWN`으로 옮기고 고객에게 HTTP 202와 `PAYMENT_UNKNOWN`을 돌려줍니다. |
| 서킷이 열려 요청을 보내지 못했을 때 | 대사 작업을 아직 시작하지 않은 시도만 `READY`로, 주문은 `PENDING`으로 되돌립니다. |
| `PAYING`·`UNKNOWN` 시도의 마지막 갱신 후 1분이 지났을 때 | 대사가 `paymentKey`로 PG를 조회하고 응답의 주문 ID와 `attemptId`를 대조합니다. 결과를 확정할 수 없으면 같은 멱등키로 승인을 다시 요청합니다. 조회 중 예외가 나면 결과 불명 상태로 두고 다음 회차에 확인합니다. |
| 시도 생성 후 30분이 지나도 결과를 모를 때 | 대사가 `MANUAL_REVIEW`로 넘기고 `ALERT`를 남깁니다. 늦게 확인된 승인은 거래 대사에서 반영합니다. |

응답을 못 받았을 때 즉시 다시 승인하는 방안도 검토했습니다. 이미 승인됐을 수 있으므로 먼저 PG 기록을 확인하고, 재전송은 대사에서 맡기로 했습니다. [승인 처리](../../services/order/core/src/main/kotlin/com/commerce/order/payment/application/ConfirmPaymentService.kt) · [PG 응답 판정](../../services/order/infra/src/main/kotlin/com/commerce/order/payment/infra/tosspayments/TossPaymentsAdapter.kt) · [대사](../../services/order/core/src/main/kotlin/com/commerce/order/reconciliation/application/ReconcilePaymentsService.kt) · [시간 설정](../../services/order/app/src/main/resources/application.yml)

## 검증

가짜 PG에서 승인 전후로 응답을 끊거나 카드사 응답을 지연시켜 다음 동작을 확인합니다.

- 같은 승인 요청이 두 번 들어와도 PG 승인은 한 번만 일어납니다. [승인 통합 시험](../../services/order/app/src/test/kotlin/com/commerce/order/payment/application/ConfirmPaymentServiceIT.kt)
- 응답을 잃으면 쿠폰과 재고를 유지합니다. 대사는 PG의 최종 결과를 반영하고, 인증이 만료되거나 카드사가 최종 거절하면 쿠폰을 해제합니다. [카드사 지연 시험](../../services/order/app/src/test/kotlin/com/commerce/order/payment/application/CardCompanyTimeoutIT.kt) · [대사 통합 시험](../../services/order/app/src/test/kotlin/com/commerce/order/reconciliation/application/ReconcilePaymentsServiceIT.kt)
- 승인 응답을 잃은 뒤 웹훅이 도착하면 주문이 결제 완료가 되고 쿠폰 사용도 확정됩니다. [결제 결과 불명 E2E 시험](../../tests/system/src/test/kotlin/com/commerce/e2e/PaymentUnknownEndToEndTest.kt)

## 운영 시 주의할 점

- **재고 점유 시간.** 30분은 수동 검토 대상으로 삼는 기준입니다. 대사는 한 번에 최대 200건을 차례로 처리하므로 실제 인계는 더 늦어질 수 있습니다. 수동 검토 중에도 쿠폰과 재고는 묶입니다. 수동 검토는 상태와 로그까지 구현했습니다. 부하 중 대사 처리량은 아직 측정하지 않았습니다. [대사 부하 시험 스크립트](../../tests/load/checks/reconcile-unknown.sh)
- **PG 콘솔에서 취소한 결제.** 대사 시 PG 상태가 `CANCELED`·`PARTIAL_CANCELED`이면 승인 이력이 있다고 보고 주문을 `PAID`로 복구합니다. 다음 날 정산 대사가 금액 차이를 `SETTLEMENT_MISMATCH`와 `ALERT`로 남깁니다. 수동 취소가 잦아지면 복구 시점에 승인액과 취소 누계를 비교해야 합니다.
- **자정을 넘긴 복구.** 서울 시각으로 자정 전에 승인되고 자정 후에 복구되면 `approved_at`에 복구 시각이 남아 일별 정산 날짜가 어긋날 수 있습니다. 이 사례가 반복되면 PG 거래 시각을 저장합니다.
- **가짜 PG의 범위.** 승인 지연 300ms는 시험 가정입니다. 실제 PG의 멱등키 보관 기간과 전체 오류 코드는 검증하지 않았습니다. 로컬·시험 프로필의 가짜 PG는 order 프로세스 메모리에 기록하므로 다른 인스턴스가 대사하면 세션을 찾지 못해 최종 거절로 판정할 수 있습니다.
