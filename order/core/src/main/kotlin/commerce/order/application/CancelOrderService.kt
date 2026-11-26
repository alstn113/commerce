package commerce.order.application

import commerce.order.domain.AttemptStatus
import commerce.order.domain.CancelFault
import commerce.order.domain.CouponCommand
import commerce.order.domain.OrderEventType
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/**
 * 취소. 부분 취소는 고른 수량에 저장된 실결제액만 환불하고 쿠폰은 건드리지 않습니다.
 * 마지막 수량까지 취소된 순간 = cancelCompletedAt, 그때 restore를 한 번 보냅니다(51 §5). 한 번에 전체 취소한 것과 결과가 같습니다.
 */
@Service
class CancelOrderService(
    private val orders: OrderRepository,
    private val attempts: PaymentAttemptRepository,
    private val products: ProductRepository,
    private val pgCancel: PgCancelHandler,
    private val outbox: CouponOutboxRepository,
    private val events: OrderEventRecorder,
    private val clock: Clock,
) {
    /** @param quantities itemId → 취소 수량. null이면 남은 전체. @return 환불액 */
    @Transactional
    operator fun invoke(orderId: Long, userId: Long, quantities: Map<Long, Int>?, fault: CancelFault): Long {
        // 주문 행 잠금: 같은 주문의 취소 두 건이 같은 수량을 두 번 환불하지 못하게 한 줄로 세웁니다.
        val paid = orders.lockPaid(orderId, userId) ?: throw ApiException(409, "ORDER_NOT_CANCELABLE")
        val active = orders.activeUnits(orderId)
        val chosen = quantities?.flatMap { (itemId, qty) ->
            val units = active.filter { it.itemId == itemId }
            if (qty <= 0 || units.size < qty) throw ApiException(400, "BAD_CANCEL_QUANTITY")
            units.takeLast(qty) // 뒤 수량부터(어느 수량이든 저장된 실결제액을 환불하므로 결과는 같음)
        } ?: active
        if (chosen.isEmpty()) throw ApiException(400, "NOTHING_TO_CANCEL")

        val refund = chosen.sumOf { it.paid }
        // 취소 멱등키는 수량 하나마다 하나. 커밋이 실패한 뒤 다른 묶음으로 다시 취소해도 같은 수량은 한 번만 환불됩니다.
        // shortcut: PG 취소를 트랜잭션 안에서 부름. 수량이 많은 주문이면 "취소 요청 행 → 커밋 → PG → 결과 기록"으로 나눕니다.
        val reason = if (fault == CancelFault.SELLER) "판매자 사정" else "고객 요청"
        chosen.filter { it.paid > 0 }.forEach { pgCancel.cancel("cancel:${it.id}", paid.attemptId, paid.paymentKey, it.paid, reason) }

        val now = clock.instant()
        orders.cancelUnits(chosen.map { it.id }, now)
        chosen.groupingBy { it.productId }.eachCount().toSortedMap().forEach { (productId, n) -> products.increaseStock(productId, n) } // 상품 ID 순서(교착 방지)
        if (chosen.size == active.size) {
            orders.markCanceled(orderId, now, fault)
            attempts.move(paid.attemptId, setOf(AttemptStatus.APPROVED), AttemptStatus.CANCELED, now)
            paid.usageId?.let { outbox.enqueue(orderId, it, CouponCommand.Restore(now, fault), now) }
            events.record(orderId, OrderEventType.CANCELED, mapOf("refundAmount" to refund, "reason" to fault.name))
        } else {
            events.record(orderId, OrderEventType.PARTIALLY_CANCELED, mapOf("refundAmount" to refund, "canceledUnits" to chosen.size))
        }
        return refund
    }
}
