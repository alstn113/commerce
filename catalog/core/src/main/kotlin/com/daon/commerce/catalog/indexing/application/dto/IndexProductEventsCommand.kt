package com.daon.commerce.catalog.indexing.application.dto

import com.daon.commerce.catalog.indexing.domain.ProductEventRecord
import com.daon.commerce.catalog.indexing.domain.RejectedProductEvent

data class IndexProductEventsCommand(
    val events: List<ProductEventRecord>,
    val rejected: List<RejectedProductEvent>,
)
