package commerce.order.payment.domain

/** PG 쪽 결제 한 건의 누적 상태(조회 API). outcome: 승인됐었음 / 최종 실패 / null(아직 승인 전·없음) */
data class PgPayment(val paymentKey: String, val outcome: PaymentOutcome?, val totalAmount: Long, val canceledAmount: Long)
