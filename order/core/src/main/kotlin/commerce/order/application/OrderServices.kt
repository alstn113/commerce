package commerce.order.application

import commerce.order.domain.AttemptStatus
import commerce.order.domain.OrderEventType
import commerce.order.domain.ReleaseReason
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant

/**
 * 장바구니 → 주문 PENDING. 가격은 이 순간 스냅샷, 재고는 조건부 차감(모자라면 전체 롤백).
 * - 장바구니는 비우지 않습니다: 결제가 실패·만료돼도 담아 둔 것이 남고, 결제 완료 때 산 수량만 뺍니다.
 * - 사용자당 결제 대기 주문은 하나: 다시 주문하면 이전 PENDING 주문을 바로 만료해 재고를 풉니다
 *   ("주문하기"를 여러 번 눌러 재고가 15분씩 묶이지 않게). 결제 중(PAYING)인 주문은 건드리지 않습니다.
 */
@Service
class PlaceOrderService(
    private val cart: CartRepository,
    private val products: ProductRepository,
    private val orders: OrderRepository,
    private val expiry: OrderExpiryHandler,
    private val policy: PaymentPolicy,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(userId: Long): Long {
        // 잠금 순서 장바구니 → 주문 → 상품. 장바구니 행 잠금이 같은 사용자의 동시 주문을 한 줄로 세웁니다
        // (READ COMMITTED에는 갭 잠금이 없어 "PENDING 주문 FOR UPDATE"만으로는 PENDING이 없을 때 아무것도 안 잠김).
        val lines = cart.lockLines(userId)
        if (lines.isEmpty()) throw ApiException(400, "CART_EMPTY")
        val now = clock.instant()
        orders.pendingIds(userId).forEach { expiry.expire(it, now, superseded = true) }
        lines.forEach { if (!products.tryDecreaseStock(it.productId, it.quantity)) throw ApiException(409, "OUT_OF_STOCK") }
        return orders.insert(userId, lines.sumOf { it.price * it.quantity }, now.plus(policy.payLimit), lines, now)
    }
}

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
            .forEach { releaser.release(orderId, it.id, it.usageId, setOf(it.status), ReleaseReason.EXPIRED_UNPAID) }
        return true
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
