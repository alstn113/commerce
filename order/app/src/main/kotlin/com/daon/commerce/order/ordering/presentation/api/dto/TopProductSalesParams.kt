package com.daon.commerce.order.ordering.presentation.api.dto

import com.daon.commerce.order.ordering.application.dto.TopProductSalesQuery
import java.time.Instant

data class TopProductSalesParams(
    val from: Instant,
    val to: Instant,
    val limit: Int,
) {
    fun toQuery(): TopProductSalesQuery {
        return TopProductSalesQuery(
            from = from,
            to = to,
            limit = limit,
        )
    }
}
