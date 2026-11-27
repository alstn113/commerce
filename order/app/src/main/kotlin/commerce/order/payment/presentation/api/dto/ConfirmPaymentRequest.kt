package commerce.order.payment.presentation.api.dto

import commerce.order.payment.application.dto.ConfirmPaymentCommand

data class ConfirmPaymentRequest(
    val paymentKey: String,
    val paymentAttemptId: String,
    val amount: Long,
) {
    fun toCommand(
        orderId: Long,
        userId: Long,
    ): ConfirmPaymentCommand {
        return ConfirmPaymentCommand(
            orderId = orderId,
            userId = userId,
            attemptId = paymentAttemptId,
            paymentKey = paymentKey,
            amount = amount,
        )
    }
}
