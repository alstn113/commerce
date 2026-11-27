package commerce.order.outbox.application.dto

import java.time.Instant

data class OrderEvent(
    val eventId: String,
    val type: String,
    val orderId: Long,
    val userId: Long,
    val occurredAt: Instant,
    val data: Map<String, Any?>,
)
