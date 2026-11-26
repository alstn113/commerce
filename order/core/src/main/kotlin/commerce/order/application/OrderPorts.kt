package commerce.order.application

import commerce.order.domain.CancelFault
import commerce.order.domain.OrderStatus
import java.time.Instant

// 저장소 포트. 조건부 전이는 이름으로 드러내고 성공 여부(Boolean)를 돌려줍니다: 경쟁하면 한쪽만 true.

data class CartLine(val productId: Long, val name: String, val price: Long, val quantity: Int)

interface ProductRepository {
    fun create(name: String, price: Long, stock: Int): Long
    fun changePrice(productId: Long, price: Long)
    /** 재고가 충분할 때만 차감(선착순). */
    fun tryDecreaseStock(productId: Long, quantity: Int): Boolean
    fun increaseStock(productId: Long, quantity: Int)
    /** 여러 상품 행을 ID 순서로 한 번에 잠급니다(교착 방지: 잠금을 두 번에 나눠 잡으면 순서가 섞임). */
    fun lockAll(productIds: Collection<Long>)
    /** 잠그지 않고 읽은 재고(잠그기 전 거르기용). */
    fun stockOf(productIds: Collection<Long>): Map<Long, Int>
    /** 모든 상품의 재고(게이트 동기화용). shortcut: 상품 수만 개까지. 넘으면 최근 주문된 상품만 고름. */
    fun allStocks(): Map<Long, Int>
}

interface CartRepository {
    fun add(userId: Long, productId: Long, quantity: Int)
    fun setQuantity(userId: Long, productId: Long, quantity: Int)
    fun remove(userId: Long, productId: Long)
    /** 가격은 장바구니에 없고 항상 지금 상품 가격입니다. */
    fun lines(userId: Long): List<CartLine>
    /** 사용자의 장바구니 행을 잠그고 읽습니다. 같은 사용자의 "주문하기"가 동시에 오면 여기서 줄을 섭니다. */
    fun lockLines(userId: Long): List<CartLine>
    fun clear(userId: Long)
    /** 결제가 끝난 수량만 장바구니에서 뺍니다(0 이하면 삭제). */
    fun removePurchased(userId: Long, quantities: Map<Long, Int>)
}

data class LockedOrder(val id: Long, val userId: Long, val status: OrderStatus, val total: Long, val payDeadline: Instant)
data class OrderUnit(val id: Long, val itemId: Long, val productId: Long, val price: Long, val paid: Long)
data class PaidOrder(val attemptId: String, val paymentKey: String, val usageId: String?)
data class HeldOrder(val attemptId: String, val paymentKey: String, val usageId: String?, val remainingPaid: Long)

interface OrderRepository {
    fun insert(userId: Long, total: Long, payDeadline: Instant, lines: List<CartLine>, now: Instant): Long
    /** 주문 행 잠금. 잠금 순서는 어디서나 orders → payment_attempts. */
    fun lock(orderId: Long, userId: Long? = null): LockedOrder?
    fun userIdOf(orderId: Long): Long
    fun paidAmount(orderId: Long): Long
    fun view(orderId: Long): Map<String, Any?>?

    /** 51 §4-2의 심판: PENDING이고 만료 전일 때만 PAYING. 만료 배치와 둘 중 하나만 true. */
    fun startPaying(orderId: Long, attemptId: String, discount: Long, now: Instant): Boolean
    /** PENDING이고 기한이 지났을 때만 EXPIRED. */
    fun expire(orderId: Long, now: Instant): Boolean
    fun markPaid(orderId: Long, attemptId: String): Boolean
    /** 카드 거절: PAYING → PENDING, 할인 되돌림 */
    fun revertToPending(orderId: Long, attemptId: String): Boolean
    fun hold(orderId: Long): Boolean
    fun markCanceled(orderId: Long, completedAt: Instant, fault: CancelFault?)
    fun setCouponResult(orderId: Long, result: String?)

    fun expiredPendingIds(now: Instant): List<Long>
    /** 이 사용자의 결제 대기(PENDING) 주문을 잠그고 ID를 돌려줍니다. */
    fun pendingIds(userId: Long): List<Long>
    /** 새 주문이 대체: PENDING일 때만 EXPIRED(기한과 무관). */
    fun supersede(orderId: Long): Boolean
    /** 상품별 주문 수량 */
    fun orderedQuantities(orderId: Long): Map<Long, Int>
    fun heldIds(): List<Long>
    /** PAID 주문을 잠그고(orders만) 결제 정보를 읽습니다. */
    fun lockPaid(orderId: Long, userId: Long): PaidOrder?
    fun lockHeld(orderId: Long): HeldOrder?

    fun units(orderId: Long): List<OrderUnit>
    fun activeUnits(orderId: Long): List<OrderUnit>
    fun applyDiscounts(discounts: Map<Long, Long>)
    fun cancelUnits(unitIds: List<Long>, now: Instant)
    /** 취소되지 않은 수량만큼 재고를 되돌림 */
    fun restockActiveUnits(orderId: Long)
}
