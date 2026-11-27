package commerce.order.payment.application

import commerce.order.order.application.port.OrderRepository
import commerce.order.outbox.domain.ReleaseReason
import commerce.order.payment.application.exception.AttemptNotFoundException
import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.domain.AttemptStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

@Service
class AbandonPaymentService(private val attempts: PaymentAttemptRepository, private val orders: OrderRepository, private val releaser: AttemptReleaseHandler, private val tx: TransactionTemplate) {
    /** 결제창 이탈: READY 시도를 닫고 쿠폰을 풉니다. 해제가 확인되면 새 시도를 열 수 있습니다. */
    operator fun invoke(orderId: Long, userId: Long, attemptId: String) {
        tx.execute {
            orders.lock(orderId, userId) ?: throw AttemptNotFoundException()
            val a = attempts.find(attemptId)?.takeIf { it.orderId == orderId } ?: throw AttemptNotFoundException()
            releaser.release(orderId, attemptId, a.usageId, setOf(AttemptStatus.READY), ReleaseReason.PAYMENT_FAILED)
        }
    }
}
