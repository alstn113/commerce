package commerce.notification.presentation.consumer.dto

import commerce.notification.application.dto.ReceiveOrderEventCommand
import commerce.notification.application.exception.InvalidOrderEventMessageException
import java.time.Instant

data class OrderEventMessage(
    val eventId: String,
    val type: String,
    val orderId: Long,
    val userId: Long,
    val occurredAt: String,
    val data: Map<String, Any?>? = null,
) {
    fun toCommand(): ReceiveOrderEventCommand {
        if (eventId.length > EVENT_ID_MAX_LENGTH) {
            throw InvalidOrderEventMessageException("event id longer than $EVENT_ID_MAX_LENGTH")
        }
        if (type.length > TYPE_MAX_LENGTH) {
            throw InvalidOrderEventMessageException("event $eventId type longer than $TYPE_MAX_LENGTH")
        }
        return ReceiveOrderEventCommand(
            eventId = eventId,
            type = type,
            orderId = orderId,
            userId = userId,
            occurredAt = Instant.parse(occurredAt),
            data = data ?: emptyMap(),
        )
    }

    companion object {
        const val EVENT_ID_MAX_LENGTH = 36
        const val TYPE_MAX_LENGTH = 40
    }
}
