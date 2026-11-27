package commerce.order.cancel.application

import commerce.order.cancel.application.exception.BadCancelQuantityException
import commerce.order.cancel.application.exception.NothingToCancelException
import commerce.order.cancel.application.exception.OrderNotCancelableException
import commerce.order.cancel.domain.CancelFault
import commerce.order.order.application.port.OrderRepository
import commerce.order.outbox.application.OrderEventRecorder
import commerce.order.outbox.application.port.CouponOutboxRepository
import commerce.order.outbox.domain.CouponCommand
import commerce.order.outbox.domain.OrderEventType
import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.domain.AttemptStatus
import commerce.order.product.application.port.ProductRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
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
    private val tx: TransactionTemplate,
) {
    /** @param quantities itemId → 취소 수량. null이면 남은 전체. @return 환불액 */
    operator fun invoke(orderId: Long, userId: Long, quantities: Map<Long, Int>?, fault: CancelFault): Long {
        val reason = if (fault == CancelFault.SELLER) "판매자 사정" else "고객 요청"
        // 1) 잠그고 고른 수량의 취소 요청을 기록한 뒤 커밋: 토스를 부르기 전에 "보낸다"가 남습니다.
        val plan = tx.execute {
            val paid = orders.lockPaid(orderId, userId) ?: throw OrderNotCancelableException()
            val active = orders.activeUnits(orderId)
            val chosen = quantities?.flatMap { (itemId, qty) ->
                val units = active.filter { it.itemId == itemId }
                if (qty <= 0 || units.size < qty) throw BadCancelQuantityException()
                units.takeLast(qty) // 뒤 수량부터(어느 수량이든 저장된 실결제액을 환불하므로 결과는 같음)
            } ?: active
            if (chosen.isEmpty()) throw NothingToCancelException()
            // 취소 멱등키는 수량 하나마다 하나. 커밋이 실패한 뒤 다른 묶음으로 다시 취소해도 같은 수량은 한 번만 환불됩니다.
            chosen.filter { it.paid > 0 }.forEach { pgCancel.record("cancel:${it.id}", paid.attemptId, paid.paymentKey, it.paid, reason) }
            chosen.map { it.id }.toSet()
        }!!
        // 2) 다시 잠그고 토스에 보낸 뒤 반영. 주문 행 잠금이 같은 결제의 취소를 한 줄로 세웁니다.
        // shortcut: 토스 응답을 기다리는 동안 커넥션 하나와 주문 행 잠금을 쥡니다. 취소가 몰리면 "보내기는 트랜잭션 밖 + 결제별 진행 중 표시"로 나눕니다.
        return tx.execute {
            val paid = orders.lockPaid(orderId, userId) ?: throw OrderNotCancelableException()
            val active = orders.activeUnits(orderId)
            val chosen = active.filter { it.id in plan } // 그사이 다른 취소가 끝낸 수량은 빠집니다
            if (chosen.isEmpty()) throw OrderNotCancelableException()
            chosen.filter { it.paid > 0 }.forEach { pgCancel.send(pgCancel.record("cancel:${it.id}", paid.attemptId, paid.paymentKey, it.paid, reason)) }

            val refund = chosen.sumOf { it.paid }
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
            refund
        }!!
    }
}
