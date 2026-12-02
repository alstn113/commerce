package com.commerce.order.payment.domain

data class PgPayment(
    val paymentKey: String,
    val status: Status,
    val totalAmount: Long,
    val canceledAmount: Long,
) {
    enum class Status {
        PENDING,
        APPROVED,
        CANCELED,
        DECLINED,
        UNKNOWN,
    }

    val wasApproved: Boolean
        get() {
            return status == Status.APPROVED || status == Status.CANCELED
        }

    fun outcomeFor(expectedAmount: Long?): PaymentOutcome? {
        return when (status) {
            Status.PENDING -> null

            Status.DECLINED -> PaymentOutcome.DECLINED

            Status.CANCELED, Status.UNKNOWN -> PaymentOutcome.UNKNOWN

            Status.APPROVED -> {
                if (totalAmount == expectedAmount && canceledAmount == 0L) {
                    PaymentOutcome.APPROVED
                } else {
                    PaymentOutcome.UNKNOWN
                }
            }
        }
    }
}
