package commerce.notification.application.port

import commerce.notification.domain.OrderEvent
import java.time.Instant

interface InboxRepository {
    /** 처음 보는 사건이면 넣고 true, 이미 받은 사건이면 false. */
    fun insertIfNew(e: OrderEvent, receivedAt: Instant): Boolean
    /** 받은 지 오래된 사건을 최대 limit개 지웁니다. @return 지운 수 */
    fun purge(before: Instant, limit: Int): Int
}
