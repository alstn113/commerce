package commerce.order.order.application

import commerce.order.order.application.port.OrderRepository
import commerce.order.outbox.application.OrderEventRecorder
import commerce.order.outbox.domain.OrderEventType
import commerce.order.outbox.domain.ReleaseReason
import commerce.order.payment.application.AttemptReleaseHandler
import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.domain.AttemptStatus
import org.springframework.stereotype.Component
import java.time.Instant

@Component
class OrderExpiryHandler(
    private val orderRepository: OrderRepository,
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val attemptReleaseHandler: AttemptReleaseHandler,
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
        val unpaidStatuses = setOf(AttemptStatus.RESERVING, AttemptStatus.READY)
        paymentAttemptRepository
            .attemptsOf(
                orderId = orderId,
                statuses = unpaidStatuses,
            ).forEach { attempt ->
                attemptReleaseHandler.release(
                    orderId = orderId,
                    attemptId = attempt.id,
                    usageId = attempt.usageId,
                    from = unpaidStatuses,
                    reason = ReleaseReason.EXPIRED_UNPAID,
                )
            }
        return true
    }

    companion object {
        const val SUPERSEDED = "SUPERSEDED"
    }
}
