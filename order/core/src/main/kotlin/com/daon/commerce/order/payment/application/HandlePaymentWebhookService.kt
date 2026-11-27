package com.daon.commerce.order.payment.application

import com.daon.commerce.order.payment.application.dto.HandlePaymentWebhookCommand
import com.daon.commerce.order.payment.application.port.PaymentAttemptRepository
import com.daon.commerce.order.payment.application.port.PaymentGatewayPort
import org.springframework.stereotype.Service

@Service
class HandlePaymentWebhookService(
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val paymentGatewayPort: PaymentGatewayPort,
    private val paymentResultHandler: PaymentResultHandler,
) {
    operator fun invoke(command: HandlePaymentWebhookCommand) {
        val attempt = paymentAttemptRepository.find(command.attemptId) ?: return
        val outcome = paymentGatewayPort.outcomeOf(command.attemptId) ?: return
        paymentResultHandler.apply(
            orderId = attempt.orderId,
            attemptId = command.attemptId,
            outcome = outcome,
        )
    }
}
