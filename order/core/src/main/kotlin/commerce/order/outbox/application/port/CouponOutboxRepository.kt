package commerce.order.outbox.application.port

import commerce.order.outbox.application.dto.OutboxRow
import commerce.order.outbox.domain.CouponCommand
import java.time.Instant

// 저장소 포트. 조건부 전이는 이름으로 드러내고 성공 여부(Boolean)를 돌려줍니다: 경쟁하면 한쪽만 true.
interface CouponOutboxRepository {
    fun enqueue(orderId: Long, usageId: String, command: CouponCommand, now: Instant)
    /** 보낼 차례인 행(대기 + 임대가 끝난 발송 중)을 SKIP LOCKED로 집어 임대를 겁니다. */
    fun claim(limit: Int, now: Instant, leaseUntil: Instant, token: String): List<OutboxRow>
    /** 임대가 아직 내 것일 때만 기록. */
    fun finish(id: Long, token: String, done: Boolean, result: String): Boolean
    fun retry(id: Long, token: String, nextAttemptAt: Instant, why: String): Boolean
}
