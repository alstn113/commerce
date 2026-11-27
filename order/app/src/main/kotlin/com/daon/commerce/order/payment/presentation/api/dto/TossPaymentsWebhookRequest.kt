package com.daon.commerce.order.payment.presentation.api.dto

data class TossPaymentsWebhookRequest(
    val eventType: Any? = null,
    val data: Any? = null,
) {
    val attemptId: String?
        get() {
            return (data as? Map<*, *>)?.get("orderId") as? String
        }
}
