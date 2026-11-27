package commerce.order.payment.application

import commerce.order.payment.application.dto.HandlePaymentWebhookCommand
import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.application.port.PaymentGatewayPort
import org.springframework.stereotype.Service

@Service
class HandlePaymentWebhookService(
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val paymentGatewayPort: PaymentGatewayPort,
    private val paymentResultHandler: PaymentResultHandler,
) {
    operator fun invoke(command: HandlePaymentWebhookCommand) {
        if (paymentAttemptRepository.find(command.attemptId) == null) {
            return
        }
        val outcome = paymentGatewayPort.outcomeOf(command.attemptId) ?: return
        paymentResultHandler.apply(
            attemptId = command.attemptId,
            outcome = outcome,
        )
    }
}
