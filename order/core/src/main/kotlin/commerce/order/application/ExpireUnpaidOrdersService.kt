package commerce.order.application

import commerce.order.domain.AttemptStatus
import commerce.order.domain.OrderEventType
import commerce.order.domain.ReleaseReason
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant

/**
 * 결제 대기 주문 만료: PENDING → EXPIRED 조건부 전이 + 재고 복구 + 사건 + PAYING에 못 간 시도의 쿠폰 해제.
 * 만료 배치(기한 지남)와 새 주문(이전 대기 주문 대체)이 함께 씁니다. 부르는 쪽 트랜잭션 안에서 실행됩니다.
 */
@Component
class OrderExpiryHandler(
    private val orders: OrderRepository,
    private val attempts: PaymentAttemptRepository,
    private val releaser: AttemptReleaseHandler,
    private val events: OrderEventRecorder,
) {
    fun expire(orderId: Long, now: Instant, superseded: Boolean = false): Boolean {
        val moved = if (superseded) orders.supersede(orderId) else orders.expire(orderId, now)
        if (!moved) return false // 이미 결제 중이거나 끝남: 51 §4-2, PAYING과 EXPIRED는 하나만 이김
        orders.restockActiveUnits(orderId)
        events.record(orderId, OrderEventType.EXPIRED, if (superseded) mapOf("reason" to "SUPERSEDED") else emptyMap())
        // PAYING에 못 간 시도(예약 중·결제창 대기): 쿠폰 응답을 받았든 못 받았든 해제를 보냅니다(묘비가 늦은 예약을 막음).
        // 결제창에서 인증까지 했어도 confirm을 부르지 않았으니 토스에서는 돈이 나가지 않습니다.
        attempts.attemptsOf(orderId, setOf(AttemptStatus.RESERVING, AttemptStatus.READY))
            // from은 읽은 상태가 아니라 둘 다: 읽은 뒤 결제 준비가 RESERVING → READY로 바꿔도 해제가 빠지지 않게(잠그지 않고 읽음).
            .forEach { releaser.release(orderId, it.id, it.usageId, setOf(AttemptStatus.RESERVING, AttemptStatus.READY), ReleaseReason.EXPIRED_UNPAID) }
        return true
    }
}

/**
 * 미결제 만료 배치. 51 §4-2: PENDING → EXPIRED 조건부 전이. 이미 PAYING이면 false라 건드리지 않습니다.
 * 그래서 "만료로 쿠폰을 푼 뒤 승인이 나는" 일이 없습니다.
 */
@Service
class ExpireUnpaidOrdersService(
    private val orders: OrderRepository,
    private val expiry: OrderExpiryHandler,
    private val clock: Clock,
    private val tx: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(): Int {
        val now = clock.instant()
        return orders.expiredPendingIds(now).count { id ->
            runCatching { tx.execute { expiry.expire(id, now) }!! }.getOrElse { log.warn("expire {} failed, next round", id, it); false }
        }
    }
}
