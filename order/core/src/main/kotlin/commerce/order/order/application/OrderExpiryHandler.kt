package commerce.order.order.application

import commerce.order.order.application.port.OrderRepository
import commerce.order.order.application.port.UnpaidAttemptReleasePort
import commerce.order.outbox.domain.OrderEventType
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
        val data = if (superseded) {
            mapOf("reason" to SUPERSEDED)
        } else {
            emptyMap()
        }
        orderEventRecorder.record(
            orderId = orderId,
            type = OrderEventType.EXPIRED,
            data = data,
        )
        unpaidAttemptReleasePort.releaseUnpaid(orderId)
        return true
    }

    companion object {
        const val SUPERSEDED = "SUPERSEDED"
    }
}
