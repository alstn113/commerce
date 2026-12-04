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
| `PAYING`·`UNKNOWN` 시도의 마지막 갱신 후 1분이 지났을 때 | 대사가 `paymentKey`로 PG를 조회합니다. 승인을 재전송해야 할 때는 같은 멱등키를 씁니다. 금액 차이나 취소를 확인한 건은 재승인하지 않고, PG 조회 장애는 다음 회차에 다시 확인합니다. |
| 시도 생성 후 30분이 지나도 결과를 모를 때 | 대사가 `MANUAL_REVIEW`로 넘기고 `ALERT`를 남깁니다. 늦게 확인된 승인은 거래 대사에서 반영합니다. |

응답을 못 받았을 때 즉시 다시 승인하는 방안도 검토했습니다. 이미 승인됐을 수 있으므로 먼저 PG 기록을 확인하고, 재전송은 대사에서 맡기로 했습니다. [PG 응답 판정](../../services/order/infra/src/main/kotlin/com/commerce/order/payment/infra/tosspayments/TossPaymentsAdapter.kt)

## 어떤 주문을 자동으로 결제 완료 처리하나요?

같은 결제 시도에서 주문 금액 전액이 승인됐고 취소된 금액이 없을 때 결제 완료로 처리합니다. 예를 들어 1만 원 주문의 승인 응답을 놓쳤더라도 PG에서 1만 원 승인을 확인하면 고객이 다시 결제할 필요가 없습니다. 반면 이미 3천 원을 취소했다면 나머지 7천 원이 어느 상품 대금인지는 PG 기록만으로 알 수 없습니다. 이때는 주문과 쿠폰을 그대로 두고 거래 대사에 금액 차이 또는 취소 내역을 남겨 담당자가 확인합니다.

처음에는 PG 콘솔에서 취소된 결제도 승인 이력이 있으면 주문을 완료하고 다음 날 정산 금액을 비교하기로 했습니다. 이 결정을 바꾼 이유는 주문을 완료하는 즉시 결제 완료 이벤트를 기록하고 쿠폰 확정을 요청하며 장바구니에서 상품을 빼기 때문입니다. 다음 날 정산 차이를 발견해도 이 작업들이 되돌아가지는 않습니다. [결제 완료 처리](../../services/order/core/src/main/kotlin/com/commerce/order/payment/application/PaymentResultHandler.kt)

토스페이먼츠 상점관리자에서는 주문 시스템을 거치지 않고 카드 결제를 전액·부분 취소할 수 있습니다. PayPal도 주문 이행 전에 개별 결제의 수납 상태를 확인하도록 안내합니다. 우아한형제들은 장애로 주문에 실패한 건을 먼저 PG에 조회해 취소하고, 다음 날 받은 PG 자료로 누락된 거래를 다시 대조합니다. 우리도 고객 주문을 복구할 때는 확인된 승인·취소 내역을 사용하고, 거래 대사와 일별 정산 대사는 별도로 유지합니다. [토스페이먼츠 상점관리자 안내](https://www.tosspayments.com/blog/articles/29795) · [PayPal 주문 이행 기준](https://developer.paypal.com/api/orders/v2/definitions/order_status/) · [우아한형제들 결제 장애 대응 사례](https://techblog.woowahan.com/15236/)

## 검증

가짜 PG에서 승인 전후로 응답을 끊거나 카드사 응답을 지연시켜 다음 동작을 확인합니다.

- 같은 승인 요청이 두 번 들어와도 PG 승인은 한 번만 일어납니다. [승인 통합 시험](../../services/order/boot/src/integrationTest/kotlin/com/commerce/order/payment/application/ConfirmPaymentServiceIT.kt)
- 응답을 잃으면 쿠폰과 재고를 유지합니다. 대사는 PG의 최종 결과를 반영하고, 인증이 만료되거나 카드사가 최종 거절하면 쿠폰을 해제합니다. [카드사 지연 시험](../../services/order/boot/src/integrationTest/kotlin/com/commerce/order/payment/application/CardCompanyTimeoutIT.kt) · [대사 통합 시험](../../services/order/boot/src/integrationTest/kotlin/com/commerce/order/reconciliation/application/ReconcilePaymentsServiceIT.kt)
- 승인 응답을 잃은 뒤 웹훅이 도착하면 주문이 결제 완료가 되고 쿠폰 사용도 확정됩니다. [결제 결과 불명 E2E 시험](../../tests/system/src/test/kotlin/com/commerce/e2e/PaymentUnknownEndToEndTest.kt)
- 승인 응답을 잃은 사이 PG에서 전액 취소했다면 웹훅, 개별 재조회, 거래 대사를 차례로 거쳐도 결제 완료 이벤트가 생기지 않습니다. 거래 대사는 취소 불일치를 기록하고, PG 승인 요청은 최초 한 번으로 끝납니다. [PG 취소 후 복구 통합 시험](../../services/order/boot/src/integrationTest/kotlin/com/commerce/order/reconciliation/application/ReconcilePaymentsServiceIT.kt)

## 운영 시 주의할 점

**첫 거래 대사가 실패한 예.** 10시 회차가 08시부터 읽다가 멈추고 13시에 PG가 복구됐다고 가정합니다. 아직 성공한 회차가 없으므로 13시 회차도 08시부터 읽습니다.

```mermaid
sequenceDiagram
    accTitle: 첫 거래 대사 실패 후 조회 기간 복구
    participant R as 거래 대사
    participant DB as 대사 실행 기록
    participant PG as 결제 PG
    rect rgba(91, 157, 255, 0.14)
        Note over R,DB: DB 트랜잭션 · 회차 시작 기록
        R->>DB: 10시 회차 시작 기록 (08시~10시)
    end
    R->>PG: 기간 내 거래 대조
    PG--xR: 조회 실패
    R->>DB: 13시 회차의 조회 시작 시각 확인
    DB-->>R: 완료 기록 없음 · 최초 시작 08시
    R->>PG: 08시~13시 거래 다시 대조
    PG-->>R: 조회 성공
    rect rgba(91, 157, 255, 0.14)
        Note over R,DB: DB 트랜잭션 · 회차 완료 기록
        R->>DB: 모든 대상 확인 후 회차 완료 기록
    end
```

- **거래 대사 중단.** 첫 회차부터 실패하면 다음 실행이 그 회차의 시작 시각까지 돌아갑니다. 점검할 때는 PG가 복구된 뒤 대사 회차가 완료됐는지, 해당 결제가 처리됐는지 함께 확인합니다. [거래 대사 통합 시험](../../services/order/boot/src/integrationTest/kotlin/com/commerce/order/reconciliation/application/ReconcileTransactionsServiceIT.kt)
- **정산 쿼리 비용.** 주문별 순액 조회는 결제 시도 1만 건이면 SQL도 1만 번 실행합니다. 프로젝트의 MySQL 8.4.13.1에서 주문당 상품 단위 1개, 취소율 10%로 데이터를 만들고 JDBC 연결 하나로 반복 조회했습니다. 1만 건을 한 번 예열한 뒤 세 번 측정한 중앙값은 2.16초였습니다. PG 호출, JPA 처리, 동시 주문 부하는 제외한 값입니다. 건별 조회는 유지하고, 영업일 거래량에서 일일 정산이 마감을 넘기거나 주문 응답이 느려지면 일괄 집계를 검토합니다. [순액 쿼리](../../services/order/infra/src/main/kotlin/com/commerce/order/payment/infra/persistence/repository/PaymentAttemptQueryRepository.kt)
- **재고 점유 시간.** 30분은 수동 검토 대상으로 삼는 기준입니다. 대사는 한 번에 최대 200건을 차례로 처리하므로 실제 인계는 더 늦어질 수 있습니다. 수동 검토 중에도 쿠폰과 재고는 묶입니다. 수동 검토는 상태와 로그까지 구현했습니다. 부하 중 대사 처리량은 아직 측정하지 않았습니다. [대사 부하 시험 스크립트](../../tests/load/checks/reconcile-unknown.sh)
- **자정을 넘긴 복구.** 서울 시각으로 자정 전에 승인되고 자정 후에 복구되면 `approved_at`에 복구 시각이 남아 일별 정산 날짜가 어긋날 수 있습니다. 이 사례가 반복되면 PG 거래 시각을 저장합니다.
- **가짜 PG의 범위.** 승인 지연 300ms는 시험 가정입니다. 데모와 E2E의 주문 서버들은 하나의 모의 PG 장부를 HTTP로 조회합니다. 모의 PG를 다시 시작하면 기록이 사라집니다. 실제 제공자의 멱등키 보관 기한과 오류별 처리 기준은 [결제 계약](../payment-provider.md)에 정리했습니다.
