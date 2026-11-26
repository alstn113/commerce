package commerce.order.application

import commerce.order.domain.AttemptStatus
import commerce.order.domain.CancelFault
import commerce.order.domain.CouponCommand
import commerce.order.domain.CouponReply
import commerce.order.domain.OrderStatus
import commerce.order.domain.PaymentOutcome
import commerce.order.domain.ReserveResult
import java.time.Instant
import java.util.concurrent.CompletableFuture

// ---- 저장소 포트. 조건부 전이는 이름으로 드러내고 성공 여부(Boolean)를 돌려줍니다: 경쟁하면 한쪽만 true. ----

data class CartLine(val productId: Long, val name: String, val price: Long, val quantity: Int)

interface ProductRepository {
    fun create(name: String, price: Long, stock: Int): Long
    fun changePrice(productId: Long, price: Long)
    /** 재고가 충분할 때만 차감(선착순). */
    fun tryDecreaseStock(productId: Long, quantity: Int): Boolean
    fun increaseStock(productId: Long, quantity: Int)
}

interface CartRepository {
    fun add(userId: Long, productId: Long, quantity: Int)
    fun setQuantity(userId: Long, productId: Long, quantity: Int)
    fun remove(userId: Long, productId: Long)
    /** 가격은 장바구니에 없고 항상 지금 상품 가격입니다. */
    fun lines(userId: Long): List<CartLine>
    fun clear(userId: Long)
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

data class Attempt(val id: String, val orderId: Long, val status: AttemptStatus, val userCouponId: Long?, val usageId: String?, val discount: Long, val amount: Long?)
data class StuckAttempt(val id: String, val paymentKey: String, val amount: Long, val createdAt: Instant)

interface PaymentAttemptRepository {
    fun create(id: String, orderId: Long, userCouponId: Long?, usageId: String?, now: Instant)
    fun openAttempts(orderId: Long): List<Attempt>
    fun attemptsOf(orderId: Long, statuses: Set<AttemptStatus>): List<Attempt>
    fun lock(id: String): Attempt?
    fun find(id: String): Attempt?
    /** from 상태일 때만 to로. 두 경로가 겹쳐도 한쪽만 true(해제를 두 번 쓰지 않게). */
    fun move(id: String, from: Set<AttemptStatus>, to: AttemptStatus, now: Instant): Boolean
    fun ready(id: String, discount: Long, amount: Long, now: Instant): Boolean
    fun startPaying(id: String, paymentKey: String, now: Instant)
    fun paymentKeyOf(id: String): String?
    fun stuck(updatedBefore: Instant): List<StuckAttempt>
    fun moveByUsage(usageId: String, from: AttemptStatus, to: AttemptStatus, now: Instant)
}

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

// ---- 바깥 포트 ----

interface CouponPort {
    fun reserve(userCouponId: Long, orderId: Long, attemptId: String, userId: Long, finalOrderAmount: Long): ReserveResult
    fun send(usageId: String, command: CouponCommand): CouponReply
}

interface PaymentGatewayPort {
    /** 승인 요청(멱등키 = attemptId). */
    fun confirm(paymentKey: String, attemptId: String, amount: Long): PaymentOutcome
    /** 결론이 났으면 APPROVED/DECLINED, 아직 승인 전이면 null(같은 키로 다시 보낼 수 있음). 조회 실패는 예외. */
    fun outcomeOf(attemptId: String): PaymentOutcome?
    /** 같은 idempotencyKey면 한 번만 취소. 실패는 예외. */
    fun cancel(paymentKey: String, reason: String, amount: Long, idempotencyKey: String)
}

interface EventPublishPort {
    /** 보내기만 하고 미래 값을 돌려줍니다. 브로커가 받으면 완료, 실패하면 예외로 완료. */
    fun publish(key: String, value: String): CompletableFuture<*>
}
