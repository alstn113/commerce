package com.commerce.order.reconciliation.application

import com.commerce.order.common.application.MonotonicClock
import com.commerce.order.common.application.PaymentPolicy
import com.commerce.order.payment.application.PaymentAttemptRepository
import com.commerce.order.payment.application.PaymentGateway
import com.commerce.order.payment.application.PaymentResultHandler
import com.commerce.order.payment.application.dto.StuckAttempt
import com.commerce.order.payment.domain.AttemptStatus
import com.commerce.order.payment.domain.PaymentOutcome
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.time.Instant

@Service
class ReconcilePaymentsService(
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val paymentGateway: PaymentGateway,
    private val paymentResultHandler: PaymentResultHandler,
    private val paymentPolicy: PaymentPolicy,
    private val clock: Clock,
    private val monotonicClock: MonotonicClock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(): Int {
        val start = monotonicClock.nanoTime()
        var processed = 0
        repeat(MAX_ROUNDS) {
            val now = clock.instant()
            val candidates = paymentAttemptRepository.findStuck(
                payingBefore = now.minus(paymentPolicy.payingReconcileAfter),
                unknownBefore = now.minus(paymentPolicy.unknownReconcileAfter),
                limit = BATCH_SIZE,
            )
            for (candidate in candidates) {
                if (budgetSpent(start)) {
                    return processed
                }
                if (process(candidate, start)) {
                    processed++
                }
            }
            if (candidates.size < BATCH_SIZE || budgetSpent(start)) {
                return processed
            }
        }
        return processed
    }

    private fun process(candidate: StuckAttempt, start: Long): Boolean {
        val claimed = try {
            paymentAttemptRepository.claim(candidate, clock.instant())
        } catch (exception: Exception) {
            log.warn("결제 시도 선점에 실패했습니다. attempt={} cause={}", candidate.id, exception.javaClass.simpleName)
            return false
        }
        if (!claimed) {
            return false
        }
        try {
            reconcileOne(candidate, start)
        } catch (exception: Exception) {
            log.warn("결제 대사에 실패했습니다. attempt={} cause={}", candidate.id, exception.javaClass.simpleName)
            if (isOverdue(candidate, clock.instant())) {
                handOverAfterFailure(candidate.id)
            }
        }
        return true
    }

    private fun budgetSpent(start: Long): Boolean {
        return monotonicClock.nanoTime() - start >= RUN_BUDGET.toNanos()
    }

    private fun handOverAfterFailure(attemptId: String) {
        try {
            if (moveToManualReview(attemptId, clock.instant())) {
                log.error("ALERT 결제 대사 실패로 수동 확인이 필요합니다. attempt={}", attemptId)
            }
        } catch (exception: Exception) {
            log.warn("수동 확인 전환에 실패했습니다. attempt={} cause={}", attemptId, exception.javaClass.simpleName)
        }
    }

    private fun reconcileOne(stuckAttempt: StuckAttempt, start: Long) {
        if (budgetSpent(start)) {
            return
        }
        val outcome = paymentGateway.outcomeOf(
            paymentKey = stuckAttempt.paymentKey,
            attemptId = stuckAttempt.id,
            amount = stuckAttempt.amount,
        ) ?: retryConfirmation(stuckAttempt, start)
        val now = clock.instant()
        if (outcome == PaymentOutcome.UNKNOWN) {
            if (isOverdue(stuckAttempt, now) && moveToManualReview(stuckAttempt.id, now)) {
                log.error(
                    "ALERT 결제 결과가 불명확해 수동 확인이 필요합니다. attempt={}",
                    stuckAttempt.id,
                )
            }
            return
        }
        paymentResultHandler.applyOutcome(
            orderId = stuckAttempt.orderId,
            attemptId = stuckAttempt.id,
            outcome = outcome,
        )
    }

    private fun retryConfirmation(stuckAttempt: StuckAttempt, start: Long): PaymentOutcome {
        // 인증 완료 시각을 모르므로 인증보다 앞선 시도 생성 시각부터 재전송 시간을 제한합니다.
        val retryBefore = stuckAttempt.createdAt.plus(minOf(RETRY_WINDOW, paymentPolicy.manualReviewAfter))
        if (budgetSpent(start) || !clock.instant().isBefore(retryBefore)) {
            return PaymentOutcome.UNKNOWN
        }
        val allowed = paymentResultHandler.maySendApproval(stuckAttempt.orderId, stuckAttempt.id, retryBefore)
        if (!allowed || budgetSpent(start)) {
            return PaymentOutcome.UNKNOWN
        }
        return paymentGateway.confirm(
            paymentKey = stuckAttempt.paymentKey,
            attemptId = stuckAttempt.id,
            amount = stuckAttempt.amount,
        )
    }

    private fun isOverdue(stuckAttempt: StuckAttempt, now: Instant): Boolean {
        return !stuckAttempt.createdAt.isAfter(now.minus(paymentPolicy.manualReviewAfter))
    }

    private fun moveToManualReview(attemptId: String, now: Instant): Boolean {
        return paymentAttemptRepository.move(
            id = attemptId,
            from = AttemptStatus.RECONCILABLE,
            to = AttemptStatus.MANUAL_REVIEW,
            now = now,
        )
    }

    companion object {
        private const val BATCH_SIZE = 200
        private const val MAX_ROUNDS = 10
        private val RUN_BUDGET = Duration.ofSeconds(50)
        private val RETRY_WINDOW = Duration.ofMinutes(10)
    }
}
