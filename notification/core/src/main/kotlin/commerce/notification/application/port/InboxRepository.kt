package commerce.notification.application.port

import commerce.notification.domain.OrderEvent
import java.time.Instant

interface InboxRepository {
    fun insertIfNew(
        event: OrderEvent,
        receivedAt: Instant,
    ): Boolean

    fun purge(
        before: Instant,
        limit: Int,
    ): Int
}
