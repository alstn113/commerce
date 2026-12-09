package com.commerce.order.ordering.application

import com.commerce.order.ordering.domain.Order
import com.commerce.order.outbox.domain.event.OrderEvent
import org.springframework.stereotype.Component
import java.time.Instant

@Component
class OrderExpiryHandler(
    private val orderRepository: OrderRepository,
    private val unpaidAttemptReleaser: UnpaidAttemptReleaser,
    private val orderEventRecorder: OrderEventRecorder,
) {
    fun expire(orderId: Long, now: Instant, superseded: Boolean = false): Boolean {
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
        recordExpiry(orderId, superseded)
        unpaidAttemptReleaser.releaseUnpaid(orderId)
        return true
    }

    fun expirePaying(order: Order, now: Instant): Boolean {
        if (!orderRepository.expirePaying(order.id, now)) {
            return false
        }
        recordExpiry(order.id, superseded = false)
        unpaidAttemptReleaser.releaseWhilePaying(order.id, checkNotNull(order.activeAttemptId))
        return true
    }

    private fun recordExpiry(orderId: Long, superseded: Boolean) {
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
    }
}
