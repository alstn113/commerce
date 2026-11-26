package commerce.order.application

import commerce.order.domain.AttemptStatus
import commerce.order.domain.OrderEventType
import commerce.order.domain.ReleaseReason
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant

/** 장바구니 → 주문 PENDING. 가격은 이 순간 스냅샷, 재고는 조건부 차감(모자라면 전체 롤백). */
@Service
class PlaceOrderService(
    private val cart: CartRepository,
    private val products: ProductRepository,
    private val orders: OrderRepository,
    private val policy: PaymentPolicy,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(userId: Long): Long {
        val lines = cart.lines(userId)
        if (lines.isEmpty()) throw ApiException(400, "CART_EMPTY")
        lines.forEach { if (!products.tryDecreaseStock(it.productId, it.quantity)) throw ApiException(409, "OUT_OF_STOCK") }
        val now = clock.instant()
        val orderId = orders.insert(userId, lines.sumOf { it.price * it.quantity }, now.plus(policy.payLimit), lines, now)
        cart.clear(userId)
        return orderId
    }
}

@Service
class GetOrderService(private val orders: OrderRepository) {
    operator fun invoke(orderId: Long): Map<String, Any?> = orders.view(orderId) ?: throw ApiException(404, "ORDER_NOT_FOUND")
}

/**
 * 미결제 만료 배치. 51 §4-2: PENDING → EXPIRED 조건부 전이. 이미 PAYING이면 false라 건드리지 않습니다.
 * 그래서 "만료로 쿠폰을 푼 뒤 승인이 나는" 일이 없습니다.
 */
@Service
class ExpireUnpaidOrdersService(
    private val orders: OrderRepository,
    private val attempts: PaymentAttemptRepository,
    private val releaser: AttemptReleaseHandler,
    private val events: OrderEventRecorder,
    private val clock: Clock,
    private val tx: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(): Int {
        val now = clock.instant()
        return orders.expiredPendingIds(now).count { id ->
            runCatching { expireOne(id, now) }.getOrElse { log.warn("expire {} failed, next round", id, it); false }
        }
    }

    private fun expireOne(id: Long, now: Instant): Boolean = tx.execute {
        if (!orders.expire(id, now)) return@execute false
        orders.restockActiveUnits(id)
        events.record(id, OrderEventType.EXPIRED)
        // PAYING에 못 간 시도(예약 중·결제창 대기): 쿠폰 응답을 받았든 못 받았든 해제를 보냅니다(묘비가 늦은 예약을 막음).
        // 결제창에서 인증까지 했어도 confirm을 부르지 않았으니 토스에서는 돈이 나가지 않습니다.
        attempts.attemptsOf(id, setOf(AttemptStatus.RESERVING, AttemptStatus.READY))
            .forEach { releaser.release(id, it.id, it.usageId, setOf(it.status), ReleaseReason.EXPIRED_UNPAID) }
        true
    }!!
}
