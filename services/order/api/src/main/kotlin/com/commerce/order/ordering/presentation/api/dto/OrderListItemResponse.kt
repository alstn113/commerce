package com.commerce.order.ordering.presentation.api.dto

import com.commerce.order.ordering.application.dto.OrderListItemResult
import java.time.Instant

data class OrderListItemResponse(
    val orderId: Long,
    val status: String,
    val totalAmount: Long,
    val discountAmount: Long,
    val paidAmount: Long,
    val canceledAmount: Long,
    val canceledUnitCount: Int,
    val itemCount: Int,
    val representativeName: String,
    val createdAt: Instant,
) {
    companion object {
        fun from(result: OrderListItemResult): OrderListItemResponse {
            return OrderListItemResponse(
                orderId = result.orderId,
                status = result.status,
                totalAmount = result.totalAmount,
                discountAmount = result.discountAmount,
                paidAmount = result.amountAfterDiscount,
                canceledAmount = result.canceledAmount,
                canceledUnitCount = result.canceledUnitCount,
                itemCount = result.lineItemCount,
                representativeName = result.representativeName,
                createdAt = result.createdAt,
            )
        }
    }
}
