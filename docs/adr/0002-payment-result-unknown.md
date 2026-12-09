---
status: accepted
date: 2026-11-26
---

# 0002. 결제 승인 응답을 잃었을 때 주문 종료와 결제 복구를 분리합니다

PG에서 카드 승인을 마친 뒤 응답만 끊길 수 있습니다. 곧바로 다시 승인하면 고객에게 중복으로 청구될 수 있고, PG가 복구될 때까지 기다리면 품절 상품의 마지막 재고가 계속 묶일 수 있습니다. 주문을 이행할 수 있는 기한까지는 재고와 쿠폰을 확보하고 PG 결과를 확인합니다. 기한이 지나 주문을 닫은 뒤에도 결제 확인은 이어 갑니다.

## 승인과 복구

| 언제 | order가 하는 일 |
|---|---|
| 승인 요청을 보낼 때 | 주문과 결제 시도를 잠그고 `PAYING`으로 커밋한 뒤 트랜잭션 밖에서 PG를 호출합니다. PG 주문 ID와 승인 멱등키에는 같은 `attemptId`를 사용합니다. |
| 응답을 받았을 때 | 기한 내 승인은 주문을 `PAID`로 확정합니다. 타임아웃이나 판정할 수 없는 응답이면 시도를 `UNKNOWN`으로 옮기고 고객에게 HTTP 202와 `PAYMENT_UNKNOWN`을 돌려줍니다. |
| 서킷이 열려 요청을 보내지 못했을 때 | 대사 작업을 아직 시작하지 않은 시도만 `READY`로, 주문은 `PENDING`으로 되돌립니다. |
| `PAYING`·`UNKNOWN` 시도의 재확인 시각이 됐을 때 | 대사가 `paymentKey`로 PG를 조회합니다. 기한 안에 승인을 재전송할 때는 같은 멱등키를 씁니다. 금액 차이나 취소를 확인한 건은 재승인하지 않고, PG 조회 장애는 다시 확인합니다. |
| 재고를 확보한 뒤 주문 이행 기한이 지났을 때 | 주문 종료와 재고 반환을 함께 커밋합니다. 선택한 쿠폰이 있으면 `RELEASE` 명령도 같은 트랜잭션에 남깁니다. 승인 결과를 잃은 결제는 계속 조회합니다. |
| 주문을 닫은 뒤 승인을 확인했을 때 | 주문 상태를 유지하고 PG 취소 의도를 DB에 저장합니다. 주문 결제 완료 이벤트와 쿠폰 확정 명령은 발행하지 않습니다. |

응답을 못 받았을 때 즉시 다시 승인하는 방안도 검토했습니다. 이미 승인됐을 수 있으므로 먼저 PG 기록을 확인하고, 재전송은 대사에서 맡기로 했습니다. [PG 응답 판정](../../services/order/infra/src/main/kotlin/com/commerce/order/payment/infra/tosspayments/TossPaymentsAdapter.kt)

gateway가 먼저 대기를 끝내면 브라우저는 주문 서버의 202를 받기 전에 504를 받거나 응답을 잃을 수 있습니다. 데모는 이 경우에도 기존 주문을 조회합니다. 주문 만료와 PG 결제 취소는 별개라, 만료 화면에서는 PG 승인 여부를 단정하지 않습니다. [승인 API 계약](../contracts/openapi/order.yaml) · [결제 장애 확인 순서](../architecture/08-observability.md#6-결제-장애에서-한-건을-확인하는-순서)

## 재고를 확보한 시각과 결제 준비 기한

12:00에 「결제하기」를 눌러 SKU 재고를 확보하고 12:14에 보낸 승인 요청의 결과를 잃었다고 가정합니다. 기본 15분의 결제 시작 기한은 12:15에 끝납니다. 진행 중인 승인은 계속 확인하되, 재고 확보 시각부터 기본 30분인 12:30에 주문 이행 기한이 끝납니다. 승인 요청을 뒤늦게 보냈다고 전체 예약 기한을 연장하지 않습니다. `commerce.reservation-limit`(환경 변수 `COMMERCE_RESERVATION_LIMIT`, 기본 `30m`)를 주문 생성 시 적용해 `orders.reservation_deadline`에 저장합니다. 설정을 바꿔도 이미 저장한 기한은 유지됩니다. 기존 미완료 주문은 마이그레이션에서 생성 시각에 30분을 더해 기한을 채웁니다.

승인 반영과 주문 만료는 같은 주문 행을 잠급니다. 승인 결과를 반영할 때는 주문과 결제 시도를 잠근 뒤 시각을 읽어 기한과 비교합니다. 만료 배치가 아직 실행되지 않았더라도 그때 이미 기한을 지났다면 승인으로 주문을 결제 완료 처리할 수 없습니다. 실제 재고 반환은 주문 종료 트랜잭션이 커밋된 시점에 이루어집니다. 쿠폰이 풀리는 시각은 별도 서비스가 `RELEASE`를 소비하는 시점에 달려 있습니다.

다른 구매는 SKU에 남은 수량만 확보할 수 있습니다. 기한이 지난 재고도 반환 커밋 전에는 판매 가능 수량에 포함되지 않습니다. 같은 구매자가 새 주문으로 자신의 `PENDING` 주문을 대체하면, 기존 주문을 닫고 재고를 반환한 다음 새 주문에서 확보하는 변경을 한 트랜잭션으로 처리합니다. 쿠폰은 본인 소유이며 유효기간이 남은 `ISSUED` 상태일 때 예약할 수 있습니다. `RESERVED`의 소유권은 현재 결제 시도에 있고, 쿠폰의 유효기간이나 주문의 이행 기한이 지났다는 이유로 다른 시도가 이를 인수할 수 없습니다.

같은 결제 시도에서 주문 금액 전액이 승인됐고 취소된 금액이 없으며 주문 이행이 가능할 때 결제 완료로 처리합니다. 예를 들어 1만 원 주문의 승인 응답을 놓쳤더라도 기한 내에 1만 원 승인을 확인하면 고객이 다시 결제할 필요가 없습니다. 반면 이미 3천 원을 취소했다면 나머지 7천 원이 어느 상품 대금인지는 PG 기록만으로 알 수 없습니다. 거래 대사에서 금액과 취소 내역을 확인합니다.

처음에는 PG 콘솔에서 취소된 결제도 승인 이력이 있으면 주문을 완료하고 다음 날 정산 금액을 비교하기로 했습니다. 이 결정을 바꾼 이유는 주문을 완료하는 즉시 결제 완료 이벤트를 기록하고 쿠폰 확정을 요청하며 장바구니에서 상품을 빼기 때문입니다. 다음 날 정산 차이를 발견해도 이 작업들이 되돌아가지는 않습니다. [결제 완료 처리](../../services/order/core/src/main/kotlin/com/commerce/order/payment/application/PaymentResultHandler.kt)

토스페이먼츠 상점관리자에서는 주문 시스템을 거치지 않고 카드 결제를 전액·부분 취소할 수 있습니다. PayPal도 주문 이행 전에 개별 결제의 수납 상태를 확인하도록 안내합니다. 우아한형제들은 장애로 주문에 실패한 건을 먼저 PG에 조회해 취소하고, 다음 날 받은 PG 자료로 누락된 거래를 다시 대조합니다. 우리도 고객 주문을 복구할 때는 확인된 승인·취소 내역을 사용하고, 거래 대사와 일별 정산 대사는 별도로 유지합니다. [토스페이먼츠 상점관리자 안내](https://www.tosspayments.com/blog/articles/29795) · [PayPal 주문 이행 기준](https://developer.paypal.com/api/orders/v2/definitions/order_status/) · [우아한형제들 결제 장애 대응 사례](https://techblog.woowahan.com/15236/)

## 종료된 주문의 쿠폰 해제와 결제 취소

쿠폰 해제는 기존 outbox 릴레이를 사용합니다. 발행에 실패하거나 쿠폰 서비스의 업무 결과를 받지 못하면 같은 명령을 다시 보냅니다. 쿠폰 서비스는 같은 사용 요청에 대한 결과를 재사용합니다. 해제 명령이 예약보다 먼저 도착했다면 `RELEASED`를 기록해 같은 결제 시도의 뒤늦은 예약을 막습니다. 늦은 승인 취소는 이미 반환한 재고나 이미 보낸 쿠폰 해제 명령을 건드리지 않습니다.

종료 뒤에는 새로운 승인 재시도를 시작하지 않습니다. 이미 PG로 보냈거나 종료 결정과 전송이 엇갈린 요청은 도착할 수 있으므로, 주문 종료 때 `expired_order_payment_recoveries`에 남긴 결제 시도를 주기적으로 조회합니다. 한 건을 가져오면 다음 조회는 `commerce.reconcile-after`(기본 `1m`) 뒤에 열립니다. PG에서 거래가 없거나 승인 전이라고 답해도 작업은 유지합니다. 최종 실패가 확인되거나 승인액이 전부 취소됐을 때 작업을 완료합니다.

늦은 승인을 발견하면 `void:<attemptId>` 멱등키로 취소 작업을 저장한 뒤 전송합니다. 취소 응답을 잃으면 PG에서 실제 취소 상태와 잔액을 확인합니다. 외부 부분 취소로 잔액이 바뀌어 저장된 취소 요청 금액과 달라졌다면 같은 키의 요청 내용을 바꾸지 않고 확인 대상으로 남깁니다. [PG 결제 계약](../payment-provider.md)

## 검증

가짜 PG에서 승인 전후로 응답을 끊거나 카드사 응답을 지연시켜 다음 동작을 확인합니다.

- 같은 승인 요청이 두 번 들어와도 PG 승인은 한 번만 일어납니다. [승인 통합 시험](../../services/order/boot/src/integrationTest/kotlin/com/commerce/order/payment/application/ConfirmPaymentServiceIT.kt)
- 응답을 잃으면 쿠폰과 재고를 유지합니다. 대사는 PG의 최종 결과를 반영하고, 인증이 만료되거나 카드사가 최종 거절하면 쿠폰을 해제합니다. [카드사 지연 시험](../../services/order/boot/src/integrationTest/kotlin/com/commerce/order/payment/application/CardCompanyTimeoutIT.kt) · [대사 통합 시험](../../services/order/boot/src/integrationTest/kotlin/com/commerce/order/reconciliation/application/ReconcilePaymentsServiceIT.kt)
- 승인 응답을 잃은 뒤 웹훅이 도착하면 주문이 결제 완료가 되고 쿠폰 사용도 확정됩니다. [결제 결과 불명 E2E 시험](../../tests/system/src/test/kotlin/com/commerce/e2e/PaymentUnknownEndToEndTest.kt)
- 승인 응답을 잃은 사이 PG에서 전액 취소했다면 웹훅, 개별 재조회, 거래 대사를 차례로 거쳐도 결제 완료 이벤트가 생기지 않습니다. 거래 대사는 취소 불일치를 기록하고, PG 승인 요청은 최초 한 번으로 끝납니다. [PG 취소 후 복구 통합 시험](../../services/order/boot/src/integrationTest/kotlin/com/commerce/order/reconciliation/application/ReconcilePaymentsServiceIT.kt)
- 이행 기한 앞뒤로 승인 반영과 주문 종료가 경합하는 경우, 쿠폰 해제 발행과 처리 결과를 잃는 경우, PG 취소 응답을 잃는 경우를 나눠 재현합니다. [예약 기한 통합 시험](../../services/order/boot/src/integrationTest/kotlin/com/commerce/order/payment/application/PaymentReservationDeadlineIT.kt)

## 운영 시 주의할 점

**첫 거래 대사가 실패한 예.** 10시 회차가 08시부터 읽다가 멈추고 13시에 PG가 복구됐다고 가정합니다. 아직 성공한 회차가 없으므로 13시 회차도 08시부터 읽습니다.

```mermaid
sequenceDiagram
    accTitle: 첫 거래 대사 실패 후 조회 기간 복구
    participant R as 거래 대사
    participant DB as 대사 실행 기록
    participant PG as 결제 PG
    activate DB
    Note over R,DB: DB 트랜잭션 · 회차 시작 기록
    R->>DB: 10시 회차 시작 기록 (08시~10시)
    deactivate DB
    R->>PG: 기간 내 거래 대조
    PG--xR: 조회 실패
    R->>DB: 13시 회차의 조회 시작 시각 확인
    DB-->>R: 완료 기록 없음 · 최초 시작 08시
    R->>PG: 08시~13시 거래 다시 대조
    PG-->>R: 조회 성공
    activate DB
    Note over R,DB: DB 트랜잭션 · 회차 완료 기록
    R->>DB: 모든 대상 확인 후 회차 완료 기록
    deactivate DB
```

- **거래 대사 중단.** 첫 회차부터 실패하면 다음 실행이 그 회차의 시작 시각까지 돌아갑니다. 점검할 때는 PG가 복구된 뒤 대사 회차가 완료됐는지, 해당 결제가 처리됐는지 함께 확인합니다. [거래 대사 통합 시험](../../services/order/boot/src/integrationTest/kotlin/com/commerce/order/reconciliation/application/ReconcileTransactionsServiceIT.kt)
- **정산 쿼리 비용.** 주문별 순액 조회는 결제 시도 1만 건이면 SQL도 1만 번 실행합니다. 프로젝트의 MySQL 8.4.13.1에서 주문당 상품 단위 1개, 취소율 10%로 데이터를 만들고 JDBC 연결 하나로 반복 조회했습니다. 1만 건을 한 번 예열한 뒤 세 번 측정한 중앙값은 2.16초였습니다. PG 호출, JPA 처리, 동시 주문 부하는 제외한 값입니다. 건별 조회는 유지하고, 영업일 거래량에서 일일 정산이 마감을 넘기거나 주문 응답이 느려지면 일괄 집계를 검토합니다. [순액 쿼리](../../services/order/infra/src/main/kotlin/com/commerce/order/payment/infra/persistence/repository/PaymentAttemptQueryRepository.kt)
- **예약 반환 지연.** 주문 이행 기한, 실제 재고 반환, 쿠폰 해제 결과, PG 취소 완료는 서로 다른 시점입니다. DB가 지연되면 재고 반환이, Kafka나 coupon이 밀리면 쿠폰 해제가, PG가 멈추면 취소 완료가 늦어집니다. 대사의 부하 중 처리량은 아직 측정하지 않았습니다. [대사 부하 시험 스크립트](../../tests/load/checks/reconcile-unknown.sh)
- **PG가 오래 응답하지 않을 때.** 실제 거래가 확인될 때까지 종료된 주문의 결제 조회가 쌓일 수 있습니다. 진행 중 결제와 종료 주문은 서로 다른 스케줄러와 잠금으로 조회합니다. 종료 주문 배치(`order-job:reconcile-closed-payments`)는 실행당 최대 10건을 확인하고 다음 실행까지 기본 10초 쉽니다. 한 시도의 다음 조회는 기본 1분 뒤에 가능합니다. 종료 주문의 PG 호출이 느려도 그 배치의 실행을 기다려 진행 중 결제를 다시 조회할 필요는 없습니다. 승인과 취소는 현재 PG 서킷 브레이커를 공유합니다. 기한을 조정할 때는 품절 SKU를 얼마나 일찍 반환하는지와 함께 미확정 결제 건수, 늦은 승인 취소 건수, 미취소 금액을 확인합니다.
- **자정을 넘긴 복구.** 서울 시각으로 자정 전에 승인되고 자정 후에 복구되면 `approved_at`에 복구 시각이 남아 일별 정산 날짜가 어긋날 수 있습니다. 이 사례가 반복되면 PG 거래 시각을 저장합니다.
- **가짜 PG의 범위.** 승인 지연 300ms는 시험 가정입니다. 데모와 E2E의 주문 서버들은 하나의 모의 PG 장부를 HTTP로 조회합니다. 모의 PG를 다시 시작하면 기록이 사라집니다. 실제 제공자의 멱등키 보관 기한과 오류별 처리 기준은 [결제 계약](../payment-provider.md)에 정리했습니다.
