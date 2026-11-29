package com.daon.commerce.order.payment.application

import com.daon.commerce.order.payment.application.dto.HandlePaymentWebhookCommand
import org.springframework.stereotype.Service

@Service
class HandlePaymentWebhookService(
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val paymentGateway: PaymentGateway,
    private val paymentResultHandler: PaymentResultHandler,
) {
    operator fun invoke(command: HandlePaymentWebhookCommand) {
        val attempt = paymentAttemptRepository.find(command.attemptId) ?: return
        val outcome = paymentGateway.outcomeOf(command.attemptId) ?: return
        paymentResultHandler.apply(
            orderId = attempt.orderId,
            attemptId = command.attemptId,
            outcome = outcome,
        )
    }
}
