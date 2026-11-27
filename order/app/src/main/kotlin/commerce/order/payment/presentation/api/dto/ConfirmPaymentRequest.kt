package commerce.order.payment.presentation.api.dto

/** 결제창 successUrl로 받은 값. orderId(토스) = paymentAttemptId. */
data class ConfirmPaymentRequest(val paymentKey: String, val paymentAttemptId: String, val amount: Long)
