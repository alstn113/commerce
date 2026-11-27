package commerce.order.payment.application

import commerce.order.outbox.application.port.CouponOutboxRepository
import commerce.order.outbox.domain.CouponCommand
import commerce.order.outbox.domain.ReleaseReason
import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.domain.AttemptStatus
import org.springframework.stereotype.Component
import java.time.Clock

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
