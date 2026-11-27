package com.daon.commerce.order.payment.application

import com.daon.commerce.order.ordering.application.port.UnpaidAttemptReleasePort
import com.daon.commerce.order.outbox.application.port.CouponOutboxRepository
import com.daon.commerce.order.outbox.domain.CouponCommand
import com.daon.commerce.order.outbox.domain.ReleaseReason
import com.daon.commerce.order.payment.application.port.PaymentAttemptRepository
import com.daon.commerce.order.payment.domain.AttemptStatus
import org.springframework.stereotype.Component
import java.time.Clock

@Component
class AttemptReleaseHandler(
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val couponOutboxRepository: CouponOutboxRepository,
    private val clock: Clock,
) : UnpaidAttemptReleasePort {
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
