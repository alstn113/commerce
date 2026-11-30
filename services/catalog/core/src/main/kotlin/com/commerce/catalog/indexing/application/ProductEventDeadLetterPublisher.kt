package com.commerce.catalog.indexing.application

import com.commerce.catalog.indexing.domain.RejectedProductEvent

interface ProductEventDeadLetterPublisher {
    fun publish(rejected: RejectedProductEvent)
}
