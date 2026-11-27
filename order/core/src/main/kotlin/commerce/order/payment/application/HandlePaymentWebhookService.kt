package commerce.order.payment.application

import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.application.port.PaymentGatewayPort
import org.springframework.stereotype.Service

/**
 * 웹훅 PAYMENT_STATUS_CHANGED. 본문은 믿지 않고 orderId만 꺼내 조회로 다시 확인합니다(토스 웹훅 가이드 권장).
 * 같은 웹훅이 여러 번 와도(최대 7회 재전송) 한 번만 반영됩니다.
 */
@Service
class HandlePaymentWebhookService(private val attempts: PaymentAttemptRepository, private val pg: PaymentGatewayPort, private val results: PaymentResultHandler) {
    operator fun invoke(attemptId: String) {
        val outcome = pg.outcomeOf(attemptId) ?: return
        if (attempts.find(attemptId) != null) results.apply(attemptId, outcome)
    }
}
