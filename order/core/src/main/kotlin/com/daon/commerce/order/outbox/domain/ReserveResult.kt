package com.daon.commerce.order.outbox.domain

sealed class ReserveResult {
    data class Reserved(
        val usageId: String,
        val discountAmount: Long,
    ) : ReserveResult()

    data class Refused(
        val status: Int,
        val reason: String,
    ) : ReserveResult()

    object NotSent : ReserveResult()

    object Unknown : ReserveResult()
}
