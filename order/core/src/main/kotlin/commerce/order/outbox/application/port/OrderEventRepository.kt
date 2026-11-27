package commerce.order.outbox.application.port

import commerce.order.outbox.application.dto.ClaimedOrderEvent
import commerce.order.outbox.domain.event.OrderEvent
import java.time.Instant

interface OrderEventRepository {
    fun record(
        orderId: Long,
        userId: Long,
        event: OrderEvent,
        occurredAt: Instant,
    )

    fun claim(
        limit: Int,
        now: Instant,
        leaseUntil: Instant,
        token: String,
    ): List<ClaimedOrderEvent>

    fun markPublished(
        id: Long,
        token: String,
    )

    fun retry(
        id: Long,
        token: String,
        nextAttemptAt: Instant,
    )

    fun purgePublished(before: Instant): Int
}
