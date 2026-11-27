package com.daon.commerce.order.ordering.application

import com.daon.commerce.order.outbox.application.port.OrderEventRepository
import com.daon.commerce.order.outbox.domain.event.OrderEvent
import com.daon.commerce.order.outbox.domain.event.OrderEventItem
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Clock

@Component
class OrderEventRecorder(
    private val orderEventRepository: OrderEventRepository,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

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

    fun itemsOf(
        orderId: Long,
        quantities: Map<Long, Int>,
    ): List<OrderEventItem>? {
        if (quantities.size > MAX_ITEMS) {
            log.warn("order event items omitted order={} products={}", orderId, quantities.size)
            return null
        }
        return quantities
            .toSortedMap()
            .map { (productId, quantity) -> OrderEventItem(productId = productId, quantity = quantity) }
    }

    companion object {
        const val MAX_ITEMS = 500
    }
}
