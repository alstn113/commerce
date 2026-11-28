package com.daon.commerce.order.ordering.application.dto

import com.daon.commerce.order.ordering.domain.OrderStatus

data class ListOrdersQuery(
    val userId: Long,
    val before: Long?,
    val size: Int,
    val status: OrderStatus?,
) {
    init {
        require(before == null || before >= 1) { "before must be positive: $before" }
        require(size in 1..MAX_SIZE) { "size must be in 1..$MAX_SIZE: $size" }
    }

    companion object {
        const val MAX_SIZE = 50
    }
}
