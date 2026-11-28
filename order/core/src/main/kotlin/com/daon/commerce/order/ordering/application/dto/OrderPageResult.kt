package com.daon.commerce.order.ordering.application.dto

data class OrderPageResult(val items: List<OrderListItemResult>, val nextCursor: Long?) {
    companion object {
        fun from(found: List<OrderListItemResult>, size: Int): OrderPageResult {
            val items = found.take(size)
            return OrderPageResult(
                items = items,
                nextCursor = if (found.size > size) items.last().orderId else null,
            )
        }
    }
}
