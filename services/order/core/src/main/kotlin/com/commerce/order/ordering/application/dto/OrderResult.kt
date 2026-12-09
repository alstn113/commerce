package com.commerce.order.ordering.application.dto

data class OrderResult(
    val orderId: Long,
    val userId: Long,
    val status: String,
    val totalAmount: Long,
    val discountAmount: Long,
    val amountAfterDiscount: Long,
    val activeAttemptId: String?,
    val couponResult: String?,
    val items: List<OrderItemResult>,
    val units: List<OrderItemUnitResult>,
    val attempts: List<PaymentAttemptResult>,
)
