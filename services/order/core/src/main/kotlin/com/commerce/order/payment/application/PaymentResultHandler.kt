package com.commerce.order.payment.application

import com.commerce.order.cart.application.CartRepository
import com.commerce.order.common.application.PaymentPolicy
import com.commerce.order.ordering.application.OrderEventRecorder
import com.commerce.order.ordering.application.OrderExpiryHandler
import com.commerce.order.ordering.application.OrderRepository
import com.commerce.order.ordering.domain.Order
import com.commerce.order.ordering.domain.OrderStatus
import com.commerce.order.outbox.application.CouponOutboxRepository
import com.commerce.order.outbox.domain.CouponCommand
import com.commerce.order.outbox.domain.ReleaseReason
import com.commerce.order.outbox.domain.event.OrderEvent
import com.commerce.order.payment.application.dto.PayOutcome
import com.commerce.order.payment.domain.AttemptStatus
import com.commerce.order.payment.domain.PaymentAttempt
import com.commerce.order.payment.domain.PaymentOutcome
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
    private val orderExpiryHandler: OrderExpiryHandler,
    private val expiredOrderPaymentRecoveryRepository: ExpiredOrderPaymentRecoveryRepository,
    private val orderEventRecorder: OrderEventRecorder,
    private val paymentPolicy: PaymentPolicy,
    private val clock: Clock,
    private val transactionTemplate: TransactionTemplate,
) {
    fun applyOutcome(orderId: Long, attemptId: String, outcome: PaymentOutcome): PayOutcome {
        return checkNotNull(
            transactionTemplate.execute {
                val order = checkNotNull(orderRepository.lock(orderId))
                val attempt = checkNotNull(paymentAttemptRepository.lock(attemptId))
                check(attempt.orderId == orderId)
                val now = clock.instant()
                if (order.status == OrderStatus.EXPIRED || expireAtDeadline(order, now)) {
                    if (order.activeAttemptId == attemptId && outcome == PaymentOutcome.APPROVED) {
                        expiredOrderPaymentRecoveryRepository.recordApproval(attemptId, now)
                    }
                    return@execute PayOutcome.ORDER_EXPIRED
                }
                if (order.activeAttemptId != attemptId || order.status != OrderStatus.PAYING) {
                    if (order.activeAttemptId == attemptId &&
                        attempt.status in setOf(AttemptStatus.APPROVED, AttemptStatus.CANCELED)
                    ) {
                        return@execute PayOutcome.PAID
                    }
                    return@execute PayOutcome.ATTEMPT_NOT_READY
                }
                check(attempt.status.awaitingPgResult)
                return@execute when (outcome) {
                    PaymentOutcome.APPROVED -> {
                        approve(order, attempt, now)
                        PayOutcome.PAID
                    }

                    PaymentOutcome.DECLINED -> {
                        decline(order, attempt)
                        PayOutcome.CARD_DECLINED
                    }

                    PaymentOutcome.UNKNOWN -> {
                        paymentAttemptRepository.move(
                            id = attemptId,
                            from = setOf(AttemptStatus.PAYING),
                            to = AttemptStatus.UNKNOWN,
                            now = now,
                        )
                        PayOutcome.PAYMENT_UNKNOWN
                    }
                }
            },
        )
    }

    fun maySendApproval(orderId: Long, attemptId: String, retryBefore: Instant): Boolean {
        return checkNotNull(
            transactionTemplate.execute {
                val order = checkNotNull(orderRepository.lock(orderId))
                val attempt = checkNotNull(paymentAttemptRepository.lock(attemptId))
                order.status == OrderStatus.PAYING &&
                    order.activeAttemptId == attemptId &&
                    attempt.status in AttemptStatus.RECONCILABLE &&
                    clock.instant().isBefore(minOf(order.reservationDeadline, retryBefore))
            },
        )
    }

    fun notSent(orderId: Long, attemptId: String, startedAt: Instant): PayOutcome {
        return checkNotNull(
            transactionTemplate.execute {
                val order = checkNotNull(orderRepository.lock(orderId))
                paymentAttemptRepository.lock(attemptId)
                val now = clock.instant()
                if (order.status == OrderStatus.EXPIRED || expireAtDeadline(order, now)) {
                    return@execute PayOutcome.ORDER_EXPIRED
                }
                val reverted = paymentAttemptRepository.revertUnsent(
                    id = attemptId,
                    untouchedBefore = startedAt.plus(paymentPolicy.payingReconcileAfter),
                    now = now,
                )
                if (reverted) {
                    orderRepository.revertToPending(
                        orderId = orderId,
                        attemptId = attemptId,
                    )
                }
                PayOutcome.PG_UNAVAILABLE
            },
        )
    }

    private fun expireAtDeadline(order: Order, now: Instant): Boolean {
        if (order.status != OrderStatus.PAYING || now.isBefore(order.reservationDeadline)) {
            return false
        }
        check(orderExpiryHandler.expirePaying(order, now))
        return true
    }

    private fun approve(order: Order, attempt: PaymentAttempt, now: Instant) {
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
                paidAmount = order.amountAfterDiscount,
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
            quantities = orderRepository.orderedSkuQuantities(order.id),
        )
    }

    private fun decline(order: Order, attempt: PaymentAttempt) {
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
