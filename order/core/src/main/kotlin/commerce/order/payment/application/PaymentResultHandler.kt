package commerce.order.payment.application

import commerce.order.cart.application.port.CartRepository
import commerce.order.order.application.port.OrderRepository
import commerce.order.outbox.application.OrderEventRecorder
import commerce.order.outbox.application.port.CouponOutboxRepository
import commerce.order.outbox.domain.CouponCommand
import commerce.order.outbox.domain.OrderEventType
import commerce.order.outbox.domain.ReleaseReason
import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.domain.PaymentOutcome
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

/** PG 결론을 주문에 반영합니다. 요청 스레드·대조 배치·웹훅이 동시에 와도 시도 행 잠금과 상태 검사로 한 번만 반영됩니다. */
@Component
class PaymentResultHandler(
    private val orders: OrderRepository,
    private val cart: CartRepository,
    private val attempts: PaymentAttemptRepository,
    private val outbox: CouponOutboxRepository,
    private val releaser: AttemptReleaseHandler,
    private val events: OrderEventRecorder,
    private val clock: Clock,
    private val tx: TransactionTemplate,
) {
    fun apply(attemptId: String, outcome: PaymentOutcome) {
        if (outcome == PaymentOutcome.UNKNOWN) return
        tx.execute {
            val owner = attempts.find(attemptId) ?: return@execute
            orders.lock(owner.orderId) // 잠금 순서 orders → payment_attempts
            val a = attempts.lock(attemptId)!!
            if (!a.status.awaitingPgResult) return@execute
            val now = clock.instant()
            if (outcome == PaymentOutcome.APPROVED) {
                attempts.approve(a.id, a.status, now)
                check(orders.markPaid(a.orderId, a.id))
                if (a.usageId != null) outbox.enqueue(a.orderId, a.usageId, CouponCommand.Confirm(a.discount), now)
                events.record(a.orderId, OrderEventType.PAID, mapOf("paidAmount" to orders.paidAmount(a.orderId), "discountAmount" to a.discount))
                cart.removePurchased(orders.userIdOf(a.orderId), orders.orderedQuantities(a.orderId)) // 산 만큼만 장바구니에서
            } else {
                // 거절: 주문은 다시 결제 가능(PENDING), 쿠폰은 해제. 다른 카드로 재결제하면 새 시도·새 사용 건입니다.
                val back = orders.revertToPending(a.orderId, a.id)
                releaser.release(a.orderId, a.id, a.usageId, setOf(a.status), ReleaseReason.PAYMENT_FAILED)
                if (back) events.record(a.orderId, OrderEventType.PAYMENT_FAILED)
            }
        }
    }
}
