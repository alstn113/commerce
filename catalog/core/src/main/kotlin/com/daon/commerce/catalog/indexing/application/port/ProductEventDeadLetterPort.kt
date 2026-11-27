package com.daon.commerce.catalog.indexing.application.port

import com.daon.commerce.catalog.indexing.domain.RejectedProductEvent

interface ProductEventDeadLetterPort {
    fun publish(rejected: RejectedProductEvent)
}
