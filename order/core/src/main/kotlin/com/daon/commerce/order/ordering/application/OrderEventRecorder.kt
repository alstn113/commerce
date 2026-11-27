package com.daon.commerce.order.ordering.application

import com.daon.commerce.order.outbox.application.port.OrderEventRepository
import com.daon.commerce.order.outbox.domain.event.OrderEvent
import org.springframework.stereotype.Component
import java.time.Clock

@Component
class OrderEventRecorder(
    private val orderEventRepository: OrderEventRepository,
    private val clock: Clock,
) {
    fun record(
        orderId: Long,
        userId: Long,
        event: OrderEvent,
    ) {
        orderEventRepository.record(
            orderId = orderId,
            userId = userId,
            event = event,
            occurredAt = clock.instant(),
        )
    }
}
