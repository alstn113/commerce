package commerce.order.application

import commerce.order.domain.CouponCommand
import java.time.Instant

// 저장소 포트. 조건부 전이는 이름으로 드러내고 성공 여부(Boolean)를 돌려줍니다: 경쟁하면 한쪽만 true.

/** command가 null이면 payload를 읽지 못한 행(배포 중 모르는 값 등). 그 행만 실패로 닫습니다. */
data class OutboxRow(val id: Long, val orderId: Long, val usageId: String, val command: CouponCommand?, val attempts: Int, val unreadable: String? = null)

interface CouponOutboxRepository {
    fun enqueue(orderId: Long, usageId: String, command: CouponCommand, now: Instant)
    /** 보낼 차례인 행(대기 + 임대가 끝난 발송 중)을 SKIP LOCKED로 집어 임대를 겁니다. */
    fun claim(limit: Int, now: Instant, leaseUntil: Instant, token: String): List<OutboxRow>
    /** 임대가 아직 내 것일 때만 기록. */
    fun finish(id: Long, token: String, done: Boolean, result: String): Boolean
    fun retry(id: Long, token: String, nextAttemptAt: Instant, why: String): Boolean
}

data class OrderEvent(val eventId: String, val type: String, val orderId: Long, val userId: Long, val occurredAt: Instant, val data: Map<String, Any?>)
data class EventRow(val id: Long, val orderId: Long, val payload: String, val attempts: Int)

interface OrderEventRepository {
    fun record(e: OrderEvent)
    /** 같은 주문에 아직 발행 안 된 앞 사건이 있으면 뒤 사건은 집지 않습니다(주문별 순서). */
    fun claim(limit: Int, now: Instant, leaseUntil: Instant, token: String): List<EventRow>
    fun markPublished(id: Long, token: String)
    fun retry(id: Long, token: String, nextAttemptAt: Instant)
    fun purgePublished(before: Instant): Int
}
