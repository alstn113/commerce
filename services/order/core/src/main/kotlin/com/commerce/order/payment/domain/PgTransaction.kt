package com.commerce.order.payment.domain

import java.time.Instant

data class PgTransaction(
    val attemptId: String,
    val kind: Kind,
    val amount: Long,
    val transactedAt: Instant,
) {
    enum class Kind {
        APPROVE,
        CANCEL,
        OTHER,
    }
}
