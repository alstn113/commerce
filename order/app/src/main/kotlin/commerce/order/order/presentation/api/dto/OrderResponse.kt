package commerce.order.order.presentation.api.dto

import commerce.order.order.application.dto.OrderView

data class OrderResponse(
    val orderId: Long,
    val userId: Long,
    val status: String,
    val totalAmount: Long,
    val discountAmount: Long,
    val paidAmount: Long,
    val activeAttemptId: String?,
    val couponResult: String?,
    val units: List<OrderUnitResponse>,
    val attempts: List<PaymentAttemptResponse>,
) {
    companion object {
        fun from(view: OrderView) = OrderResponse(
            orderId = view.orderId,
            userId = view.userId,
            status = view.status,
            totalAmount = view.totalAmount,
            discountAmount = view.discountAmount,
            paidAmount = view.paidAmount,
            activeAttemptId = view.activeAttemptId,
            couponResult = view.couponResult,
            units = view.units.map { OrderUnitResponse.from(it) },
            attempts = view.attempts.map { PaymentAttemptResponse.from(it) },
        )
    }
}
