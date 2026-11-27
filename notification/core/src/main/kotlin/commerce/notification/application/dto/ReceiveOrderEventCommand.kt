package commerce.notification.application.dto

import commerce.notification.domain.OrderEvent
import java.time.Instant

data class ReceiveOrderEventCommand(
    val eventId: String,
    val type: String,
    val orderId: Long,
    val userId: Long,
    val occurredAt: Instant,
    val data: Map<String, Any?>,
) {
    fun toOrderEvent(): OrderEvent {
        return OrderEvent(
            eventId = eventId,
            type = type,
            orderId = orderId,
            userId = userId,
            occurredAt = occurredAt,
            data = data,
        )
    }
}
