package com.daon.commerce.order.ordering.application

import com.daon.commerce.order.ordering.application.port.OrderRepository
import com.daon.commerce.order.ordering.application.port.UnpaidAttemptReleasePort
import com.daon.commerce.order.outbox.domain.event.OrderEvent
import org.springframework.stereotype.Component
import java.time.Instant

@Component
class OrderExpiryHandler(
    private val orderRepository: OrderRepository,
    private val unpaidAttemptReleasePort: UnpaidAttemptReleasePort,
    private val orderEventRecorder: OrderEventRecorder,
) {
    fun expire(
        orderId: Long,
        now: Instant,
        superseded: Boolean = false,
    ): Boolean {
        val moved = if (superseded) {
            orderRepository.supersede(orderId)
        } else {
            orderRepository.expire(
                orderId = orderId,
                now = now,
            )
        }
        if (!moved) {
            return false
        }
        orderRepository.restockActiveUnits(orderId)
        val event = if (superseded) {
            OrderEvent.Superseded
        } else {
            OrderEvent.Expired
        }
        orderEventRecorder.record(
            orderId = orderId,
            userId = orderRepository.findUserId(orderId),
            event = event,
        )
        unpaidAttemptReleasePort.releaseUnpaid(orderId)
        return true
    }
}
