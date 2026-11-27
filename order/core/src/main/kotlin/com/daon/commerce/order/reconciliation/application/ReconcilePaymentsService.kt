package com.daon.commerce.order.reconciliation.application

import com.daon.commerce.order.common.application.PaymentPolicy
import com.daon.commerce.order.payment.application.PaymentResultHandler
import com.daon.commerce.order.payment.application.dto.StuckAttempt
import com.daon.commerce.order.payment.application.port.PaymentAttemptRepository
import com.daon.commerce.order.payment.application.port.PaymentGatewayPort
import com.daon.commerce.order.payment.domain.AttemptStatus
import com.daon.commerce.order.payment.domain.PaymentOutcome
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant

@Service
class ReconcilePaymentsService(
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val paymentGatewayPort: PaymentGatewayPort,
    private val paymentResultHandler: PaymentResultHandler,
    private val paymentPolicy: PaymentPolicy,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(): Int {
        val now = clock.instant()
        val stuckAttempts = paymentAttemptRepository.findStuck(
            updatedBefore = now.minus(paymentPolicy.reconcileAfter),
            limit = BATCH_SIZE,
        )
        stuckAttempts.forEach { stuckAttempt ->
            try {
                reconcileOne(stuckAttempt, now)
            } catch (exception: Exception) {
                handleFailure(
                    stuckAttempt = stuckAttempt,
                    now = now,
                    exception = exception,
                )
            }
        }
        return stuckAttempts.size
    }

    private fun handleFailure(
        stuckAttempt: StuckAttempt,
        now: Instant,
        exception: Exception,
    ) {
        log.warn("reconcile {} failed, next round", stuckAttempt.id, exception)
        if (isOverdue(stuckAttempt, now) && handOverAfterFailure(stuckAttempt.id)) {
            log.error("ALERT attempt {} could not be applied for 30m, handed to manual review", stuckAttempt.id)
            return
        }
        try {
            paymentAttemptRepository.touch(
                id = stuckAttempt.id,
                now = clock.instant(),
            )
        } catch (pushBackException: Exception) {
            log.warn("reconcile {} could not be pushed back", stuckAttempt.id, pushBackException)
        }
    }

    private fun handOverAfterFailure(attemptId: String): Boolean {
        try {
            return moveToManualReview(attemptId, clock.instant())
        } catch (exception: Exception) {
            log.warn("reconcile {} could not be handed to manual review", attemptId, exception)
            return false
        }
    }

    private fun reconcileOne(
        stuckAttempt: StuckAttempt,
        now: Instant,
    ) {
        val claimed = paymentAttemptRepository.touch(
            id = stuckAttempt.id,
            now = now,
        )
        if (!claimed) {
            return
        }
        val outcome = outcomeAtPg(stuckAttempt)
        if (outcome == PaymentOutcome.UNKNOWN) {
            if (isOverdue(stuckAttempt, now) && moveToManualReview(stuckAttempt.id, now)) {
                log.error(
                    "ALERT attempt {} unresolved, handed to manual review (coupon stays RESERVED)",
                    stuckAttempt.id,
                )
            }
            return
        }
        paymentResultHandler.apply(
            orderId = stuckAttempt.orderId,
            attemptId = stuckAttempt.id,
            outcome = outcome,
        )
    }

    private fun outcomeAtPg(stuckAttempt: StuckAttempt): PaymentOutcome {
        try {
            return paymentGatewayPort.outcomeOf(stuckAttempt.id) ?: paymentGatewayPort.confirm(
                paymentKey = stuckAttempt.paymentKey,
                attemptId = stuckAttempt.id,
                amount = stuckAttempt.amount,
            )
        } catch (exception: Exception) {
            log.warn("reconcile {} PG lookup failed, treat as unknown", stuckAttempt.id, exception)
            return PaymentOutcome.UNKNOWN
        }
    }

    private fun isOverdue(
        stuckAttempt: StuckAttempt,
        now: Instant,
    ): Boolean {
        return !stuckAttempt.createdAt.isAfter(now.minus(paymentPolicy.manualReviewAfter))
    }

    private fun moveToManualReview(
        attemptId: String,
        now: Instant,
    ): Boolean {
        return paymentAttemptRepository.move(
            id = attemptId,
            from = setOf(AttemptStatus.PAYING, AttemptStatus.UNKNOWN),
            to = AttemptStatus.MANUAL_REVIEW,
            now = now,
        )
    }

    companion object {
        const val BATCH_SIZE = 200
    }
}
