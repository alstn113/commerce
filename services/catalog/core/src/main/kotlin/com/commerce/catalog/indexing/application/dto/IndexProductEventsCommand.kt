package com.commerce.catalog.indexing.application.dto

import com.commerce.catalog.indexing.domain.ProductEventRecord
import com.commerce.catalog.indexing.domain.RejectedProductEvent

data class IndexProductEventsCommand(val events: List<ProductEventRecord>, val rejected: List<RejectedProductEvent>)
