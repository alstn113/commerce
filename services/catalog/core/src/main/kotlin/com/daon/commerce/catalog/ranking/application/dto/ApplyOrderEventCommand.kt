package com.daon.commerce.catalog.ranking.application.dto

import com.daon.commerce.catalog.ranking.domain.SaleDirection
import com.daon.commerce.catalog.ranking.domain.SoldItem
import java.time.Instant

data class ApplyOrderEventCommand(
    val eventId: String,
    val direction: SaleDirection,
    val paidAt: Instant?,
    val items: List<SoldItem>?,
)
