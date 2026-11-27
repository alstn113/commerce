package commerce.order.payment.application

import commerce.order.outbox.application.port.CouponOutboxRepository
import commerce.order.outbox.domain.CouponCommand
import commerce.order.outbox.domain.ReleaseReason
import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.domain.AttemptStatus
import org.springframework.stereotype.Component
import java.time.Clock

@Component
class AttemptReleaseHandler(
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val couponOutboxRepository: CouponOutboxRepository,
    private val clock: Clock,
) {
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
