package commerce.order.application

import commerce.order.domain.AttemptStatus
import commerce.order.domain.ReleaseReason
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

@Service
class AbandonPaymentService(private val attempts: PaymentAttemptRepository, private val orders: OrderRepository, private val releaser: AttemptReleaseHandler, private val tx: TransactionTemplate) {
    /** 결제창 이탈: READY 시도를 닫고 쿠폰을 풉니다. 해제가 확인되면 새 시도를 열 수 있습니다. */
    operator fun invoke(orderId: Long, userId: Long, attemptId: String) {
        tx.execute {
            orders.lock(orderId, userId) ?: throw ApiException(404, "ATTEMPT_NOT_FOUND")
            val a = attempts.find(attemptId)?.takeIf { it.orderId == orderId } ?: throw ApiException(404, "ATTEMPT_NOT_FOUND")
            releaser.release(orderId, attemptId, a.usageId, setOf(AttemptStatus.READY), ReleaseReason.PAYMENT_FAILED)
        }
    }
}
