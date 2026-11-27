package commerce.notification.presentation.consumer.dto

import commerce.notification.domain.OrderEvent
import java.time.Instant

data class OrderEventMessage(
    val eventId: String,
    val type: String,
    val orderId: Long,
    val userId: Long,
    val occurredAt: String,
    val data: Map<String, Any?>? = null,
) {
    fun toOrderEvent() = OrderEvent(
        eventId = eventId,
        type = type,
        orderId = orderId,
        userId = userId,
        occurredAt = Instant.parse(occurredAt),
        data = data ?: emptyMap(),
    )
}
