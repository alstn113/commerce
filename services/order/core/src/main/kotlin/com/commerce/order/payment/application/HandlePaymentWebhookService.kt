package com.commerce.order.payment.application

import com.commerce.order.payment.application.dto.HandlePaymentWebhookCommand
import org.springframework.stereotype.Service

@Service
class HandlePaymentWebhookService(
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val paymentGateway: PaymentGateway,
    private val paymentResultHandler: PaymentResultHandler,
) {
    operator fun invoke(command: HandlePaymentWebhookCommand) {
        val attempt = paymentAttemptRepository.find(command.attemptId) ?: return
        if (!attempt.status.awaitingPgResult) {
            return
        }
        val paymentKey = paymentAttemptRepository.findPaymentKey(command.attemptId) ?: return
        val amount = attempt.amount ?: return
        val outcome = paymentGateway.outcomeOf(
            paymentKey = paymentKey,
            attemptId = command.attemptId,
            amount = amount,
        ) ?: return
        paymentResultHandler.applyOutcome(
            orderId = attempt.orderId,
            attemptId = command.attemptId,
            outcome = outcome,
        )
    }
}
