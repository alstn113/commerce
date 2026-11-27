package commerce.order.order.application.port

import commerce.order.cancel.domain.CancelFault
import commerce.order.cart.application.dto.CartLine
import commerce.order.order.application.dto.HeldOrder
import commerce.order.order.application.dto.LockedOrder
import commerce.order.order.application.dto.OrderUnit
import commerce.order.order.application.dto.OrderView
import commerce.order.order.application.dto.PaidOrder
import java.time.Instant

interface OrderRepository {
    fun insert(userId: Long, total: Long, payDeadline: Instant, lines: List<CartLine>, now: Instant): Long
    /** 주문 행 잠금. 잠금 순서는 어디서나 orders → payment_attempts. */
    fun lock(orderId: Long, userId: Long? = null): LockedOrder?
    fun userIdOf(orderId: Long): Long
    fun paidAmount(orderId: Long): Long
    fun view(orderId: Long): OrderView?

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
