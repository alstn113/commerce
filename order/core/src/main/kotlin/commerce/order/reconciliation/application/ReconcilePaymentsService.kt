package commerce.order.reconciliation.application

import commerce.order.common.application.PaymentPolicy
import commerce.order.payment.application.PaymentResultHandler
import commerce.order.payment.application.dto.StuckAttempt
import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.application.port.PaymentGatewayPort
import commerce.order.payment.domain.AttemptStatus
import commerce.order.payment.domain.PaymentOutcome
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
        val stuckAttempts = paymentAttemptRepository.stuck(now.minus(paymentPolicy.reconcileAfter))
        stuckAttempts.forEach { stuckAttempt ->
            runCatching { reconcileOne(stuckAttempt, now) }
                .onFailure { exception ->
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
        exception: Throwable,
    ) {
        log.warn("reconcile {} failed, next round", stuckAttempt.id, exception)
        val handedOver = isOverdue(stuckAttempt, now) &&
            runCatching { moveToManualReview(stuckAttempt.id, clock.instant()) }.getOrDefault(false)
        if (handedOver) {
            log.error("ALERT attempt {} could not be applied for 30m, handed to manual review", stuckAttempt.id)
            return
        }
        runCatching {
            paymentAttemptRepository.touch(
                id = stuckAttempt.id,
                now = clock.instant(),
            )
        }.onFailure { touchException ->
            log.warn("reconcile {} could not be pushed back", stuckAttempt.id, touchException)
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
        val outcome = runCatching { lookUpOrConfirm(stuckAttempt) }.getOrDefault(PaymentOutcome.UNKNOWN)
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
            attemptId = stuckAttempt.id,
            outcome = outcome,
        )
    }

    private fun lookUpOrConfirm(stuckAttempt: StuckAttempt): PaymentOutcome {
        return paymentGatewayPort.outcomeOf(stuckAttempt.id) ?: paymentGatewayPort.confirm(
            paymentKey = stuckAttempt.paymentKey,
            attemptId = stuckAttempt.id,
            amount = stuckAttempt.amount,
        )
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
}
