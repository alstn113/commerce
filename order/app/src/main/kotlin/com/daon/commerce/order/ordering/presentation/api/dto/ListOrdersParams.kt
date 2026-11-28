package com.daon.commerce.order.ordering.presentation.api.dto

import com.daon.commerce.order.ordering.application.dto.ListOrdersQuery
import com.daon.commerce.order.ordering.domain.OrderStatus
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Positive

data class ListOrdersParams(
    @field:Positive
    val before: Long?,
    @field:Min(1)
    @field:Max(MAX_SIZE)
    val size: Int?,
    val status: OrderStatus?,
) {
    fun toQuery(userId: Long): ListOrdersQuery {
        return ListOrdersQuery(
            userId = userId,
            before = before,
            size = size ?: DEFAULT_SIZE,
            status = status,
        )
    }

    companion object {
        const val MAX_SIZE = ListOrdersQuery.MAX_SIZE.toLong()
        private const val DEFAULT_SIZE = 20
    }
}
