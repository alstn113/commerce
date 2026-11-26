package commerce.order.application

import commerce.order.domain.AttemptStatus
import commerce.order.domain.CouponCommand
import commerce.order.domain.ReleaseReason
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.util.UUID

data class PayResult(val status: Int, val code: String, val attemptId: String?, val amount: Long? = null)

/** 업무 규칙 위반. presentation이 상태 코드로 바꿉니다. */
class ApiException(val status: Int, val code: String) : RuntimeException(code)

/** 시간 정책(51 §5 예시: 결제 제한 15분). config가 설정 값으로 만듭니다. */
data class PaymentPolicy(val payLimit: Duration, val reconcileAfter: Duration, val manualReviewAfter: Duration)

/** 릴레이 임대 기한: 쿠폰 HTTP 읽기 타임아웃(3초)보다 충분히 길게 */
val LEASE: Duration = Duration.ofSeconds(30)

/**
 * 시도 해제. 만료·이탈·예약 실패·거절·확정 거절 보상이 함께 씁니다.
 * from 상태인 시도만 옮기므로, 경쟁하는 두 경로 중 한쪽만 outbox에 해제를 씁니다. 쿠폰이 없으면 바로 CLOSED.
 * 부르는 쪽의 트랜잭션 안에서 실행됩니다.
 */
@Component
class AttemptReleaseHandler(private val attempts: PaymentAttemptRepository, private val outbox: CouponOutboxRepository, private val clock: Clock) {
    fun release(orderId: Long, attemptId: String, usageId: String?, from: Set<AttemptStatus>, reason: ReleaseReason) {
        val now = clock.instant()
        val to = if (usageId == null) AttemptStatus.CLOSED else AttemptStatus.RELEASING
        if (attempts.move(attemptId, from, to, now) && usageId != null) {
            outbox.enqueue(orderId, usageId, CouponCommand.Release(reason), now)
        }
    }
}

/** 주문 사건 기록. 상태를 바꾸는 트랜잭션 안에서 부릅니다(상태 변경과 사건이 함께 커밋되거나 함께 사라짐). */
@Component
class OrderEventRecorder(private val events: OrderEventRepository, private val orders: OrderRepository, private val clock: Clock) {
    fun record(orderId: Long, type: String, data: Map<String, Any?> = emptyMap()) {
        events.record(OrderEvent(UUID.randomUUID().toString(), type, orderId, orders.userIdOf(orderId), clock.instant(), data))
    }
}
