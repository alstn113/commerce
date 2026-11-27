package commerce.order.outbox.application.port

import commerce.order.outbox.application.dto.ClaimedCouponCommand
import commerce.order.outbox.domain.CouponCommand
import java.time.Instant

interface CouponOutboxRepository {
    fun enqueue(
        orderId: Long,
        usageId: String,
        command: CouponCommand,
        now: Instant,
    )

    fun claim(
        limit: Int,
        now: Instant,
        leaseUntil: Instant,
        token: String,
    ): List<ClaimedCouponCommand>

    fun finish(
        id: Long,
        token: String,
        done: Boolean,
        result: String,
    ): Boolean

    fun postpone(
        id: Long,
        token: String,
        nextAttemptAt: Instant,
        why: String,
    ): Boolean

    fun retry(
        id: Long,
        token: String,
        nextAttemptAt: Instant,
        why: String,
    ): Boolean
}
