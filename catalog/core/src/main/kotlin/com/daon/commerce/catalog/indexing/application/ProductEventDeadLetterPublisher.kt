package com.daon.commerce.catalog.indexing.application

import com.daon.commerce.catalog.indexing.domain.RejectedProductEvent

interface ProductEventDeadLetterPublisher {
    fun publish(rejected: RejectedProductEvent)
}
