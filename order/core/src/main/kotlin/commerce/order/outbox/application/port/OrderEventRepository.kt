package commerce.order.outbox.application.port

import commerce.order.outbox.application.dto.EventRow
import commerce.order.outbox.application.dto.OrderEvent
import java.time.Instant

interface OrderEventRepository {
    fun record(e: OrderEvent)
    /** 같은 주문에 아직 발행 안 된 앞 사건이 있으면 뒤 사건은 집지 않습니다(주문별 순서). */
    fun claim(limit: Int, now: Instant, leaseUntil: Instant, token: String): List<EventRow>
    fun markPublished(id: Long, token: String)
    fun retry(id: Long, token: String, nextAttemptAt: Instant)
    fun purgePublished(before: Instant): Int
}
