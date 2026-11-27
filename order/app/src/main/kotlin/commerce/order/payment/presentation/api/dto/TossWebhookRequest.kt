package commerce.order.payment.presentation.api.dto

data class TossWebhookRequest(
    val eventType: String? = null,
    val data: Data? = null,
) {
    data class Data(val orderId: String? = null)
}
