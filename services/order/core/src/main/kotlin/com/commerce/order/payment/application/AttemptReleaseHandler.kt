package com.commerce.order.payment.application

import com.commerce.order.ordering.application.UnpaidAttemptReleaser
import com.commerce.order.outbox.application.CouponOutboxRepository
import com.commerce.order.outbox.domain.CouponCommand
import com.commerce.order.outbox.domain.ReleaseReason
import com.commerce.order.payment.domain.AttemptStatus
import org.springframework.stereotype.Component
import java.time.Clock

@Component
class AttemptReleaseHandler(
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val couponOutboxRepository: CouponOutboxRepository,
    private val clock: Clock,
    private val expiredOrderPaymentRecoveryRepository: ExpiredOrderPaymentRecoveryRepository,
) : UnpaidAttemptReleaser {
    override fun releaseUnpaid(orderId: Long) {
        val unpaidStatuses = setOf(AttemptStatus.RESERVING, AttemptStatus.READY)
        paymentAttemptRepository
            .attemptsOf(
                orderId = orderId,
                statuses = unpaidStatuses,
            ).forEach { attempt ->
                release(
                    orderId = orderId,
                    attemptId = attempt.id,
                    usageId = attempt.usageId,
                    from = unpaidStatuses,
                    reason = ReleaseReason.EXPIRED_UNPAID,
                )
            }
    }

    override fun releaseWhilePaying(orderId: Long, attemptId: String) {
        val attempt = checkNotNull(paymentAttemptRepository.lock(attemptId))
        check(attempt.orderId == orderId && attempt.status.awaitingPgResult)
        expiredOrderPaymentRecoveryRepository.enqueue(attemptId, orderId, clock.instant())
        release(
            orderId = orderId,
            attemptId = attemptId,
            usageId = attempt.usageId,
            from = setOf(attempt.status),
            reason = ReleaseReason.EXPIRED_UNPAID,
        )
    }

    fun release(
        orderId: Long,
        attemptId: String,
        usageId: String?,
        from: Set<AttemptStatus>,
        reason: ReleaseReason,
    ) {
        val now = clock.instant()
        val moved = paymentAttemptRepository.move(
            id = attemptId,
            from = from,
            to = AttemptStatus.afterRelease(usageId),
            now = now,
        )
        if (moved && usageId != null) {
            couponOutboxRepository.enqueue(
                orderId = orderId,
                usageId = usageId,
                command = CouponCommand.Release(reason),
                now = now,
            )
        }
    }
}
