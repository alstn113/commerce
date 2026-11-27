package commerce.order.payment.domain

/** PG 정산 한 줄. 취소는 음수. */
data class PgSettlement(val attemptId: String, val amount: Long, val fees: Long, val payOut: Long)
