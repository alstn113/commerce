package com.daon.commerce.order.ordering.presentation.api.dto

import com.daon.commerce.order.ordering.application.dto.OrderPageResult

data class OrderListResponse(val items: List<OrderListItemResponse>, val nextBefore: Long?) {
    companion object {
        fun from(result: OrderPageResult): OrderListResponse {
            return OrderListResponse(
                items = result.items.map { item -> OrderListItemResponse.from(item) },
                nextBefore = result.nextCursor,
            )
        }
    }
}
