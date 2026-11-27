package commerce.order.cancel.application

import commerce.order.order.application.port.OrderRepository
import commerce.order.outbox.application.OrderEventRecorder
import commerce.order.outbox.domain.OrderEventType
import commerce.order.outbox.domain.ReleaseReason
import commerce.order.payment.application.AttemptReleaseHandler
import commerce.order.payment.domain.AttemptStatus
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

/** 확정이 거절돼 이행을 멈춘 주문(HOLD): 승인 취소 → CANCELED + release(APPROVAL_CANCELED). 51 §4-3. */
@Service
class CancelHeldOrdersService(
    private val orders: OrderRepository,
    private val pgCancel: PgCancelHandler,
    private val releaser: AttemptReleaseHandler,
    private val events: OrderEventRecorder,
    private val clock: Clock,
    private val tx: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(): Int {
        val ids = orders.heldIds()
        ids.forEach { id -> runCatching { cancelOne(id) }.onFailure { log.error("ALERT hold cancel failed order={}", id, it) } }
        return ids.size
    }

    private fun cancelOne(id: Long) {
        // 남은 금액 전부 취소는 망취소와 같은 키(void:)를 씁니다: 어느 경로로 오든 한 결제의 전액 취소는 한 번.
        // 기록(커밋) → 다시 잠그고 보내기·반영. 이유는 PgCancelHandler 참고.
        val reason = "쿠폰 확정 실패로 주문 취소"
        tx.execute { orders.lockHeld(id)?.takeIf { it.remainingPaid > 0 }?.let { pgCancel.record("void:${it.attemptId}", it.attemptId, it.paymentKey, it.remainingPaid, reason) } }
        tx.execute {
            // 확정 재시도 중에 일부 수량이 이미 취소됐을 수 있으니, 남은 실결제액만 취소합니다.
            val h = orders.lockHeld(id) ?: return@execute
            if (h.remainingPaid > 0) pgCancel.send(pgCancel.record("void:${h.attemptId}", h.attemptId, h.paymentKey, h.remainingPaid, reason))
            val now = clock.instant()
            orders.restockActiveUnits(id)
            orders.cancelUnits(orders.activeUnits(id).map { it.id }, now)
            orders.markCanceled(id, now, null)
            releaser.release(id, h.attemptId, h.usageId, setOf(AttemptStatus.APPROVED), ReleaseReason.APPROVAL_CANCELED)
            events.record(id, OrderEventType.CANCELED, mapOf("refundAmount" to h.remainingPaid, "reason" to "COUPON_CONFIRM_REJECTED"))
        }
    }
}
