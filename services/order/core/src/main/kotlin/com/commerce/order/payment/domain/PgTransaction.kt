package com.commerce.order.payment.domain

data class PgTransaction(val attemptId: String, val kind: Kind, val amount: Long) {
    enum class Kind {
        APPROVE,
        CANCEL,
        OTHER,
    }
}
