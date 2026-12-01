---
status: accepted
date: 2026-11-26
---

# 0002. 결제 승인 응답을 잃으면 「실패」가 아니라 「모름」으로 둔다

> **결론:** 승인 요청 전에 `PAYING`을 먼저 커밋하고, PG 호출은 트랜잭션 밖에서 합니다. 타임아웃·알 수 없는 오류는 실패가 아니라 `UNKNOWN`(결과 불명)으로 두고, 쿠폰 예약과 재고를 쥔 채 같은 키로 PG에 조회·재전송해 맞춥니다. 시도 생성 뒤 30분이 지나도 결론이 없으면 수동 검토 대상이 되고, 실제 인계는 대사 순서에 따라 더 늦을 수 있습니다. **가짜 PG로 재현 시험을 했고, 수치 측정은 없습니다.**

## 배경과 문제 (Context and Problem Statement)

- 트래픽 단계: 단계와 무관. 부하가 아니라 「외부 호출 응답을 잃는다」는 실패 가정에서 출발 `[가정]`
- 결제 승인은 PG(토스페이먼츠 모양의 **가짜 PG**) 호출입니다. 호출은 요청이 닿았는지, 승인됐는지 모른 채 끝날 수 있습니다(타임아웃, 처리 중 응답, 카드사 응답 지연).
- 이때 쿠폰은 이미 `RESERVED`, 재고는 이미 차감된 상태입니다. 승인이 실제로 났는데 주문이 실패로 보이면 **돈은 나가고 쿠폰·재고는 풀리는** 어긋남이 생깁니다.

## 고려한 선택지 (Considered Options)

- A. 응답이 없으면 실패로 보고 쿠폰·재고를 되돌림
- B. 응답이 없으면 즉시 같은 요청을 자동 재시도
- **C. 「결과 불명」 상태를 두고 PG에 조회·대조**

## 결정 (Decision Outcome)

고른 선택지: "C. 「결과 불명」 상태를 두고 PG에 조회·대조".

| 단계 | 하는 일 |
|---|---|
| 승인 시작 | 주문·시도 행을 잠그고 `PAYING`으로 **먼저 커밋** |
| PG 호출 | 트랜잭션 밖. PG 주문 ID와 멱등키에 같은 `attemptId`를 씀 |
| 결과 분류 | 승인 `APPROVED`, 최종 거절 코드만 `DECLINED`, 타임아웃·그 밖의 오류는 `UNKNOWN` |
| 모름 | 시도를 `UNKNOWN`으로 옮기고 응답 `PAYMENT_UNKNOWN`. 쿠폰은 `RESERVED`, 재고는 차감 유지 |
| 대사 | 1분 지난 `PAYING`·`UNKNOWN` 시도를 PG에 조회하고, 기록이 없거나 상태를 판정할 수 없으면 같은 키로 승인을 다시 보냄. 결론이 나면 결과 반영 |
| 사람에게 | 시도 생성 시각부터 30분이 지나도 결론이 없으면 `MANUAL_REVIEW`로 넘기고 쿠폰은 예약 상태 유지. 늦게 난 승인은 거래 대사가 반영 |
| 보내지 않음 | 서킷이 열려 호출 자체를 안 한 경우는 「모름」과 구분해, 대사가 아직 건드리지 않은 시도만 `READY`, 주문을 `PENDING`으로 되돌림 |

- **이유:** 「모름」을 「실패」로 바꾸면 돈과 쿠폰이 어긋나므로, 모르는 동안은 쥔 채로 묻습니다. 같은 `attemptId`를 키로 쓰면 다시 보내도 PG가 이중 승인하지 않는다고 기대할 수 있습니다.
- 설정: `reconcile-after` 1분, `manual-review-after` 30분 (`services/order/app/src/main/resources/application.yml`).

### 확인 방법 (Confirmation)

- 원천: 아래 표의 시험들: `services/order/app/src/test/kotlin/com/commerce/order/payment/application/CardCompanyTimeoutIT.kt`, `services/order/app/src/test/kotlin/com/commerce/order/payment/application/ConfirmPaymentServiceIT.kt`, `services/order/app/src/test/kotlin/com/commerce/order/reconciliation/application/ReconcilePaymentsServiceIT.kt`, `tests/system/src/test/kotlin/com/commerce/order/acceptance/PaymentUnknownAcceptanceTest.kt`

가짜 PG에 장애를 끼워 넣는 통합 시험입니다.

| 시나리오 | 시험 |
|---|---|
| 카드사 응답 지연 → 쿠폰 `RESERVED`·재고 유지 → 승인되면 대조가 `PAID`로 | `CardCompanyTimeoutIT`: `카드사 응답이 늦으면 결과 불명으로 쿠폰·재고를 쥐고 카드사가 승인하면 대조가 결제 완료로 맞춘다` |
| 카드사가 결국 실패 → 쿠폰 해제 | `CardCompanyTimeoutIT`: `카드사가 결국 실패하면 최종 실패로 보고 쿠폰을 푼다` |
| 30분 넘게 결론 없음 → 사람에게, 나중 승인은 거래 대사가 반영 | `CardCompanyTimeoutIT`: `카드사 결론이 30분 넘게 안 나면 사람에게 넘기고 나중에 승인이 나면 거래 대사가 반영한다` |
| 승인된 뒤 응답을 잃음 → 예약 유지, 대조로 확인 | `ReconcilePaymentsServiceIT`: `승인 응답을 잃으면 예약을 유지하고 대조로 결제 완료를 확인한다` |
| PG에 닿기 전에 끊김 → 같은 멱등키로 재전송 | `ReconcilePaymentsServiceIT`: `PG에 닿기 전에 끊긴 승인은 같은 멱등키로 다시 보낸다` |
| 처리 중 응답 → 같은 키로 재전송해 승인 | `ReconcilePaymentsServiceIT`: `처리 중 응답은 결과 불명으로 보고 같은 키로 다시 보내 승인한다` |
| PG 조회도 안 됨 → 30분 뒤 사람에게, 쿠폰은 예약 | `ReconcilePaymentsServiceIT`: `PG 조회조차 안 되면 30분 뒤 사람에게 넘기고 쿠폰은 예약 상태로 둔다` |
| 인증 유효 시간(10분)이 지나 PG가 받지 않음 → 최종 실패, 쿠폰 해제 | `ReconcilePaymentsServiceIT`: `인증 10분이 지나도록 승인이 안 닿았으면 최종 실패로 보고 쿠폰을 푼다` |
| 일시 오류를 거절로 오해하지 않음 | `ReconcilePaymentsServiceIT`: `PG 일시 오류를 카드 거절로 오해해 쿠폰을 풀지 않는다` |
| 웹훅이 오면 결제와 쿠폰 확정이 끝남 | `acceptance/PaymentUnknownAcceptanceTest`: `승인 응답을 잃어도 쿠폰은 예약된 채 기다리고 웹훅이 오면 결제와 쿠폰 확정이 끝난다` |
| `confirm`이 두 번 와도 승인은 한 번 | `ConfirmPaymentServiceIT`: `confirm이 두 번 와도 PG 승인은 한 번만 한다` |

## 선택지별 장단점 (Pros and Cons of the Options)

### A. 응답이 없으면 실패로 보고 쿠폰·재고를 되돌림

- 나쁨: 승인이 이미 났다면 돈과 쿠폰이 어긋남
- 근거: 구현하지 않음. 채택안이 이렇게 동작하지 않도록 고정한 시험: `PG 일시 오류를 카드 거절로 오해해 쿠폰을 풀지 않는다`

### B. 응답이 없으면 즉시 같은 요청을 자동 재시도

- 나쁨: 이중 승인 위험을 키 하나에 기대게 됨. 승인은 자동 재시도하지 않고 대사 배치가 맡기로 함 `[판단]`
- 근거: 시험하지 않음

### C. 「결과 불명」 상태를 두고 PG에 조회·대조

- 판단: 채택
- 근거: 위 「확인 방법」

## 한계와 더 볼 것 (More Information)

- PG는 **가짜**(`FakeTossPayments`)입니다. 실제 토스페이먼츠와의 동작 차이(멱등키 보관 기간, 오류 코드 전부)는 확인하지 않았습니다. 승인 지연 300ms는 `[가정]`입니다.
- 장애 주입 시험이라 **발생 빈도나 부하 중 대사 처리량은 말할 수 없습니다.** 대사는 한 회차에 최대 200건을 한 건씩 차례로 처리합니다(`ReconcilePaymentsService`). 불명 건이 많으면 한 회차가 건수 × (PG 지연 + DB)만큼 걸리는 구조입니다. 이를 재는 스크립트(`tests/load/checks/reconcile-unknown.sh`)는 있으나 결과를 싣지 않았습니다.
- 「모름」인 동안 재고와 쿠폰을 쥡니다. 불명 건이 쌓이면 재고가 묶입니다. 30분은 수동 검토로 넘기는 조건(시도 생성 시각 기준)일 뿐 점유 시간의 상한이 아닙니다. 대사가 한 회차 최대 200건을 차례로 처리하므로 실제 인계는 더 늦을 수 있고, 그 뒤는 사람이 풀 때까지입니다.
- 사람이 확인하는 절차는 `ALERT` 로그와 `MANUAL_REVIEW` 상태까지만 구현했습니다.
- 「모름」인 동안 PG에서 결제가 취소되면(운영자가 PG 콘솔에서 직접 취소한 경우) 어댑터가 `CANCELED`·`PARTIAL_CANCELED`도 승인으로 읽어 주문이 `PAID`가 됩니다. 다음 날 정산 대사가 시도별 금액(내부 2만 원, PG 0원)을 비교해 `SETTLEMENT_MISMATCH`와 `ALERT`로 잡으므로 자동 판정에 잔액 확인을 더하지 않았습니다. 운영자 수동 취소가 잦아지면 승인 복구에 `snapshot()`의 승인액·취소 누계 비교를 넣습니다.
- 서울 자정 직전에 승인되고 응답을 잃어 자정 뒤에 대사로 복구된 결제는 `approved_at`이 복구 시각이라 일별 정산에서 날짜가 갈려 불일치(수동 확인)로 잡힙니다. 돈이 틀리는 쪽이 아니라 확인 항목이 늘어나는 쪽이라 두었고, 자주 보이면 PG 거래 시각을 `approved_at`에 저장합니다.
- 가짜 PG는 세션·멱등 결과를 order 프로세스 메모리에 둡니다. order를 여러 대 띄우면 한 대에서 승인한 시도를 다른 대의 대사가 「세션 없음」(최종 거절)으로 판정할 수 있습니다. 실제 PG는 상태를 PG가 가지므로 가짜 PG만의 한계이고, 여러 대로 띄운 학습 배포에서 가짜 PG를 쓸 때만 문제가 됩니다(지금은 `local`·`test` 프로필 전용).

코드 위치:

| 단계 | 위치 |
|---|---|
| 승인 시작 | `services/order/core/src/main/kotlin/com/commerce/order/payment/application/ConfirmPaymentService.kt` |
| PG 호출 | `services/order/infra/src/main/kotlin/com/commerce/order/payment/infra/tosspayments/TossPaymentsAdapter.kt` |
| 결과 분류 | 같은 어댑터 `outcomeOfFailure` |
| 모름 | `ConfirmPaymentService` |
| 대사 | `services/order/core/src/main/kotlin/com/commerce/order/reconciliation/application/ReconcilePaymentsService.kt` |
| 사람에게 | 같은 서비스, `ReconcileTransactionsService` |
| 보내지 않음 | `PaymentResultHandler.notSent` |
