package com.daon.commerce.order.ordering.presentation.api.dto

import com.daon.commerce.order.ordering.application.dto.OrderResult

data class OrderResponse(
    val orderId: Long,
    val userId: Long,
    val status: String,
    val totalAmount: Long,
    val discountAmount: Long,
    val paidAmount: Long,
    val activeAttemptId: String?,
    val couponResult: String?,
    val items: List<OrderItemResponse>,
    val units: List<OrderUnitResponse>,
    val attempts: List<PaymentAttemptResponse>,
) {
    companion object {
        fun from(result: OrderResult): OrderResponse {
            return OrderResponse(
                orderId = result.orderId,
                userId = result.userId,
                status = result.status,
                totalAmount = result.totalAmount,
                discountAmount = result.discountAmount,
                paidAmount = result.paidAmount,
                activeAttemptId = result.activeAttemptId,
                couponResult = result.couponResult,
                items = result.items.map { item -> OrderItemResponse.from(item) },
                units = result.units.map { unit -> OrderUnitResponse.from(unit) },
                attempts = result.attempts.map { attempt -> PaymentAttemptResponse.from(attempt) },
            )
        }
    }
}
