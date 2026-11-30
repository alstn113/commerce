package com.daon.commerce.order.payment.domain

data class PgSettlement(
    val attemptId: String,
    val amount: Long,
    val fees: Long,
    val payOut: Long,
) {
    val payOutConsistent: Boolean
        get() {
            return payOut == amount - fees
        }
}
