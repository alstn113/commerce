package commerce.order.payment.domain

/** PG 정산 한 줄. 취소는 음수. */
data class PgSettlement(val attemptId: String, val amount: Long, val fees: Long, val payOut: Long) {
    /** 줄 안에서 지급액 = 금액 − 수수료인가(수수료율은 계약마다 달라 비교하지 않음) */
    val payOutConsistent get() = payOut == amount - fees
}
