package commerce.order.infra.toss

import java.time.Instant

/**
 * 토스페이먼츠 코어 API 모양의 클라이언트(2026-11-26 확인, 문서 59 §6). 가짜(FakeTossPayments)와 나중에 붙일 실제 HTTP 구현이 같은 모양입니다.
 * 사가는 이것을 직접 모르고, TossPaymentAdapter가 PaymentGatewayPort로 바꿔 줍니다.
 * - confirm      = POST /v1/payments/confirm {paymentKey, orderId, amount} + Idempotency-Key
 * - getByOrderId = GET  /v1/payments/orders/{orderId}   (없으면 null)
 * - cancel       = POST /v1/payments/{paymentKey}/cancel {cancelReason, cancelAmount} + Idempotency-Key
 * 토스 orderId는 결제마다 고유해야 하므로 우리 주문 ID가 아니라 paymentAttemptId를 넣습니다.
 * 출처: https://docs.tosspayments.com/reference , https://docs.tosspayments.com/reference/using-api/idempotency-key
 */
interface TossPaymentsClient {
    /** @throws TossApiException 토스가 오류로 답함 @throws PgTimeoutException 응답을 못 받음(결과 모름) */
    fun confirm(paymentKey: String, orderId: String, amount: Long, idempotencyKey: String): TossPayment
    fun getByOrderId(orderId: String): TossPayment?
    fun cancel(paymentKey: String, cancelReason: String, cancelAmount: Long, idempotencyKey: String): TossPayment
    /** GET /v1/transactions?startDate&endDate: 승인·취소마다 거래 하나(페이지는 startingAfter·limit, 여기서는 한 번에) */
    fun transactions(from: Instant, to: Instant): List<TossTransaction>
    /** GET /v1/settlements?startDate&endDate(soldDate 기준): 결제 다음 날부터 조회됨 */
    fun settlements(soldDate: java.time.LocalDate): List<TossSettlement>
}

/** 거래 하나. status: DONE(승인) / CANCELED·PARTIAL_CANCELED(취소). amount는 그 거래의 금액(양수). */
data class TossTransaction(val transactionKey: String, val paymentKey: String, val orderId: String, val status: String, val amount: Long, val transactionAt: Instant)

/** 정산 한 줄. 취소 거래는 amount·fees·payOutAmount가 음수(가정: 문서에서 부호를 확인 못 함). */
data class TossSettlement(val paymentKey: String, val orderId: String, val transactionKey: String, val amount: Long, val fees: Long, val payOutAmount: Long, val soldDate: java.time.LocalDate)

/** Payment 객체 중 쓰는 필드. status: READY, IN_PROGRESS, DONE, CANCELED, PARTIAL_CANCELED, ABORTED, EXPIRED */
data class TossPayment(val paymentKey: String, val orderId: String, val status: String, val totalAmount: Long, val balanceAmount: Long)

class TossApiException(val httpStatus: Int, val code: String) : RuntimeException("$httpStatus $code")

class PgTimeoutException : RuntimeException("PG timeout")
