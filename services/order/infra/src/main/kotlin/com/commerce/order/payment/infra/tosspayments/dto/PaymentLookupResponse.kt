package com.commerce.order.payment.infra.tosspayments.dto

data class PaymentLookupResponse(
    val paymentKey: String,
    val orderId: String,
    val status: String,
    val totalAmount: Long,
    val balanceAmount: Long,
    val lastTransactionKey: String? = null,
    val cancels: List<Cancel>? = null,
) {
    data class Cancel(
        val transactionKey: String,
        val cancelAmount: Long,
        val cancelReason: String,
        val cancelStatus: String,
        val refundableAmount: Long,
    )
}
