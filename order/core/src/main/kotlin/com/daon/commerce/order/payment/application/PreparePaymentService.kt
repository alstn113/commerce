package com.daon.commerce.order.payment.application

import com.daon.commerce.order.ordering.application.exception.OrderNotFoundException
import com.daon.commerce.order.ordering.application.port.OrderRepository
import com.daon.commerce.order.outbox.application.port.CouponPort
import com.daon.commerce.order.outbox.domain.ReleaseReason
import com.daon.commerce.order.outbox.domain.ReserveResult
import com.daon.commerce.order.outbox.domain.usageIdOf
import com.daon.commerce.order.payment.application.dto.PayOutcome
import com.daon.commerce.order.payment.application.dto.PayResult
import com.daon.commerce.order.payment.application.dto.PreparePaymentCommand
import com.daon.commerce.order.payment.application.exception.AttemptInProgressException
import com.daon.commerce.order.payment.application.exception.OrderExpiredException
import com.daon.commerce.order.payment.application.exception.OrderNotPayableException
import com.daon.commerce.order.payment.application.port.PaymentAttemptRepository
import com.daon.commerce.order.payment.domain.AttemptStatus
import com.daon.commerce.order.payment.domain.PaymentAttempt
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.util.UUID

@Service
class PreparePaymentService(
    private val orderRepository: OrderRepository,
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val couponPort: CouponPort,
    private val attemptReleaseHandler: AttemptReleaseHandler,
    private val clock: Clock,
    private val transactionTemplate: TransactionTemplate,
) {
    operator fun invoke(command: PreparePaymentCommand): PayResult {
        val (attempt, total) = checkNotNull(transactionTemplate.execute { openAttempt(command) })
        if (attempt.isReady) {
            return PayResult(
                outcome = PayOutcome.READY,
                attemptId = attempt.id,
                amount = attempt.amount,
            )
        }
        var discount = 0L
        val userCouponId = command.userCouponId
        if (userCouponId != null) {
            val reserved = couponPort.reserve(
                userCouponId = userCouponId,
                orderId = command.orderId,
                attemptId = attempt.id,
                userId = command.userId,
                finalOrderAmount = total,
            )
            when (reserved) {
                is ReserveResult.Reserved -> discount = reserved.discountAmount

                is ReserveResult.Refused -> {
                    releaseReserving(
                        orderId = command.orderId,
                        attemptId = attempt.id,
                        usageId = null,
                    )
                    return PayResult(
                        outcome = PayOutcome.COUPON_REFUSED,
                        attemptId = attempt.id,
                        couponRefusal = reserved,
                    )
                }

                ReserveResult.NotSent -> {
                    releaseReserving(
                        orderId = command.orderId,
                        attemptId = attempt.id,
                        usageId = null,
                    )
                    return PayResult(
                        outcome = PayOutcome.COUPON_UNAVAILABLE,
                        attemptId = attempt.id,
                    )
                }

                ReserveResult.Unknown -> {
                    releaseReserving(
                        orderId = command.orderId,
                        attemptId = attempt.id,
                        usageId = attempt.usageId,
                    )
                    return PayResult(
                        outcome = PayOutcome.COUPON_UNAVAILABLE,
                        attemptId = attempt.id,
                    )
                }
            }
        }
        val amount = total - discount
        if (amount <= 0) {
            releaseReserving(
                orderId = command.orderId,
                attemptId = attempt.id,
                usageId = attempt.usageId,
            )
            return PayResult(
                outcome = PayOutcome.AMOUNT_TOO_SMALL,
                attemptId = attempt.id,
            )
        }
        val ready = paymentAttemptRepository.ready(
            id = attempt.id,
            discount = discount,
            amount = amount,
            now = clock.instant(),
        )
        if (!ready) {
            return PayResult(
                outcome = PayOutcome.ORDER_EXPIRED,
                attemptId = attempt.id,
            )
        }
        return PayResult(
            outcome = PayOutcome.READY,
            attemptId = attempt.id,
            amount = amount,
        )
    }

    private fun releaseReserving(
        orderId: Long,
        attemptId: String,
        usageId: String?,
    ) {
        transactionTemplate.execute {
            attemptReleaseHandler.release(
                orderId = orderId,
                attemptId = attemptId,
                usageId = usageId,
                from = setOf(AttemptStatus.RESERVING),
                reason = ReleaseReason.PAYMENT_FAILED,
            )
        }
    }

    private fun openAttempt(command: PreparePaymentCommand): Pair<PaymentAttempt, Long> {
        val order = orderRepository.lock(
            orderId = command.orderId,
            userId = command.userId,
        ) ?: throw OrderNotFoundException()
        val now = clock.instant()
        if (!order.isPayable) {
            throw OrderNotPayableException()
        }
        if (order.isExpiredAt(now)) {
            throw OrderExpiredException()
        }
        val openAttempt = paymentAttemptRepository.openAttempts(command.orderId).firstOrNull()
        if (openAttempt != null) {
            if (openAttempt.reusableFor(command.userCouponId)) {
                return openAttempt to order.total
            }
            throw AttemptInProgressException()
        }
        val attemptId = UUID.randomUUID().toString()
        val usageId = command.userCouponId?.let { userCouponId ->
            usageIdOf(
                paymentAttemptId = attemptId,
                userCouponId = userCouponId,
            )
        }
        paymentAttemptRepository.create(
            id = attemptId,
            orderId = command.orderId,
            userCouponId = command.userCouponId,
            usageId = usageId,
            now = now,
        )
        val attempt = PaymentAttempt(
            id = attemptId,
            orderId = command.orderId,
            status = AttemptStatus.RESERVING,
            userCouponId = command.userCouponId,
            usageId = usageId,
            discount = 0,
            amount = null,
        )
        return attempt to order.total
    }
}
