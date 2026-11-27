package commerce.order.payment.application

import commerce.order.cart.application.port.CartRepository
import commerce.order.order.application.OrderEventRecorder
import commerce.order.order.application.port.OrderRepository
import commerce.order.outbox.application.port.CouponOutboxRepository
import commerce.order.outbox.domain.CouponCommand
import commerce.order.outbox.domain.OrderEventType
import commerce.order.outbox.domain.ReleaseReason
import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.domain.AttemptStatus
import commerce.order.payment.domain.PaymentAttempt
import commerce.order.payment.domain.PaymentOutcome
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant

@Component
class PaymentResultHandler(
    private val orderRepository: OrderRepository,
    private val cartRepository: CartRepository,
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val couponOutboxRepository: CouponOutboxRepository,
    private val attemptReleaseHandler: AttemptReleaseHandler,
    private val orderEventRecorder: OrderEventRecorder,
    private val clock: Clock,
    private val transactionTemplate: TransactionTemplate,
) {
    fun apply(
        attemptId: String,
        outcome: PaymentOutcome,
    ) {
        if (outcome == PaymentOutcome.UNKNOWN) {
            return
        }
        transactionTemplate.execute {
            applyLocked(
                attemptId = attemptId,
                outcome = outcome,
            )
        }
    }

    fun notSent(attemptId: String) {
        transactionTemplate.execute {
            val owner = paymentAttemptRepository.find(attemptId) ?: return@execute
            orderRepository.lock(owner.orderId)
            val attempt = checkNotNull(paymentAttemptRepository.lock(attemptId))
            if (attempt.status != AttemptStatus.PAYING) {
                return@execute
            }
            orderRepository.revertToPending(
                orderId = attempt.orderId,
                attemptId = attempt.id,
            )
            paymentAttemptRepository.move(
                id = attempt.id,
                from = setOf(AttemptStatus.PAYING),
                to = AttemptStatus.READY,
                now = clock.instant(),
            )
        }
    }

    private fun applyLocked(
        attemptId: String,
        outcome: PaymentOutcome,
    ) {
        val owner = paymentAttemptRepository.find(attemptId) ?: return
        orderRepository.lock(owner.orderId)
        val attempt = checkNotNull(paymentAttemptRepository.lock(attemptId))
        if (!attempt.status.awaitingPgResult) {
            return
        }
        val now = clock.instant()
        if (outcome == PaymentOutcome.APPROVED) {
            approve(attempt, now)
        } else {
            decline(attempt)
        }
    }

    private fun approve(
        attempt: PaymentAttempt,
        now: Instant,
    ) {
        paymentAttemptRepository.approve(
            id = attempt.id,
            from = attempt.status,
            now = now,
        )
        check(
            orderRepository.markPaid(
                orderId = attempt.orderId,
                attemptId = attempt.id,
            ),
        )
        val usageId = attempt.usageId
        if (usageId != null) {
            couponOutboxRepository.enqueue(
                orderId = attempt.orderId,
                usageId = usageId,
                command = CouponCommand.Confirm(attempt.discount),
                now = now,
            )
        }
        orderEventRecorder.record(
            orderId = attempt.orderId,
            type = OrderEventType.PAID,
            data = mapOf(
                "paidAmount" to orderRepository.paidAmount(attempt.orderId),
                "discountAmount" to attempt.discount,
            ),
        )
        cartRepository.removePurchased(
            userId = orderRepository.userIdOf(attempt.orderId),
            quantities = orderRepository.orderedQuantities(attempt.orderId),
        )
    }

    private fun decline(attempt: PaymentAttempt) {
        val reverted = orderRepository.revertToPending(
            orderId = attempt.orderId,
            attemptId = attempt.id,
        )
        attemptReleaseHandler.release(
            orderId = attempt.orderId,
            attemptId = attempt.id,
            usageId = attempt.usageId,
            from = setOf(attempt.status),
            reason = ReleaseReason.PAYMENT_FAILED,
        )
        if (reverted) {
            orderEventRecorder.record(
                orderId = attempt.orderId,
                type = OrderEventType.PAYMENT_FAILED,
            )
        }
    }
}
