package com.daon.commerce.notification.application.dto

import com.daon.commerce.notification.domain.OrderEvent
import com.daon.commerce.notification.domain.OrderEventDetail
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
