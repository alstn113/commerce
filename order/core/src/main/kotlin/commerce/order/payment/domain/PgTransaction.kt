package commerce.order.payment.domain

import java.time.Instant

/** PG 거래 하나(승인 또는 취소). 거래 대사의 후보를 찾는 데 씁니다. */
data class PgTransaction(val attemptId: String, val kind: Kind, val amount: Long, val at: Instant) {
    enum class Kind { APPROVE, CANCEL }
}
