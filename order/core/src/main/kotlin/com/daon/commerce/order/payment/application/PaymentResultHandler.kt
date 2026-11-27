package com.daon.commerce.order.payment.application

import com.daon.commerce.order.cart.application.port.CartRepository
import com.daon.commerce.order.common.application.PaymentPolicy
import com.daon.commerce.order.ordering.application.OrderEventRecorder
import com.daon.commerce.order.ordering.application.port.OrderRepository
import com.daon.commerce.order.ordering.domain.Order
import com.daon.commerce.order.outbox.application.port.CouponOutboxRepository
import com.daon.commerce.order.outbox.domain.CouponCommand
import com.daon.commerce.order.outbox.domain.ReleaseReason
import com.daon.commerce.order.outbox.domain.event.OrderEvent
import com.daon.commerce.order.payment.application.port.PaymentAttemptRepository
import com.daon.commerce.order.payment.domain.PaymentAttempt
import com.daon.commerce.order.payment.domain.PaymentOutcome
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
    private val paymentPolicy: PaymentPolicy,
    private val clock: Clock,
    private val transactionTemplate: TransactionTemplate,
) {
    fun apply(
        orderId: Long,
        attemptId: String,
        outcome: PaymentOutcome,
    ) {
        if (outcome == PaymentOutcome.UNKNOWN) {
            return
        }
        transactionTemplate.execute {
            val order = checkNotNull(orderRepository.lock(orderId))
            val attempt = checkNotNull(paymentAttemptRepository.lock(attemptId))
            if (!attempt.status.awaitingPgResult) {
                return@execute
            }
            if (outcome == PaymentOutcome.APPROVED) {
                approve(
                    order = order,
                    attempt = attempt,
                )
            } else {
                decline(
                    order = order,
                    attempt = attempt,
                )
            }
        }
    }

    fun notSent(
        orderId: Long,
        attemptId: String,
        startedAt: Instant,
    ) {
        transactionTemplate.execute {
            orderRepository.lock(orderId)
            val reverted = paymentAttemptRepository.revertUnsent(
                id = attemptId,
                untouchedBefore = startedAt.plus(paymentPolicy.reconcileAfter),
                now = clock.instant(),
            )
            if (reverted) {
                orderRepository.revertToPending(
                    orderId = orderId,
                    attemptId = attemptId,
                )
            }
        }
    }

    private fun approve(
        order: Order,
        attempt: PaymentAttempt,
    ) {
        val now = clock.instant()
        paymentAttemptRepository.approve(
            id = attempt.id,
            from = attempt.status,
            now = now,
        )
        check(
            orderRepository.markPaid(
                orderId = order.id,
                attemptId = attempt.id,
            ),
        )
        val usageId = attempt.usageId
        if (usageId != null) {
            couponOutboxRepository.enqueue(
                orderId = order.id,
                usageId = usageId,
                command = CouponCommand.Confirm(attempt.discount),
                now = now,
            )
        }
        val orderedQuantities = orderRepository.orderedQuantities(order.id)
        orderEventRecorder.record(
            orderId = order.id,
            userId = order.userId,
            event = OrderEvent.Paid(
                paidAmount = order.paid,
                discountAmount = attempt.discount,
                paidAt = now,
                items = orderEventRecorder.itemsOf(
                    orderId = order.id,
                    quantities = orderedQuantities,
                ),
            ),
        )
        cartRepository.removePurchased(
            userId = order.userId,
            quantities = orderedQuantities,
        )
    }

    private fun decline(
        order: Order,
        attempt: PaymentAttempt,
    ) {
        val reverted = orderRepository.revertToPending(
            orderId = order.id,
            attemptId = attempt.id,
        )
        attemptReleaseHandler.release(
            orderId = order.id,
            attemptId = attempt.id,
            usageId = attempt.usageId,
            from = setOf(attempt.status),
            reason = ReleaseReason.PAYMENT_FAILED,
        )
        if (reverted) {
            orderEventRecorder.record(
                orderId = order.id,
                userId = order.userId,
                event = OrderEvent.PaymentFailed,
            )
        }
    }
}
