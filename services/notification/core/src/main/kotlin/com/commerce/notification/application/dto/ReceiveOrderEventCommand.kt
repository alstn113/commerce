package com.commerce.notification.application.dto

import com.commerce.notification.domain.OrderEvent
import com.commerce.notification.domain.OrderEventDetail
import java.time.Instant

data class ReceiveOrderEventCommand(
    val eventId: String,
    val type: String,
    val orderId: Long,
    val userId: Long,
    val occurredAt: Instant,
    val detail: OrderEventDetail?,
) {
    fun toOrderEvent(): OrderEvent {
        return OrderEvent(
            eventId = eventId,
            type = type,
            orderId = orderId,
            userId = userId,
            occurredAt = occurredAt,
            detail = detail,
        )
    }
}
