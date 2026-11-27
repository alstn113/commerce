package com.daon.commerce.catalog.indexing.domain

object ProductEventTopics {
    const val PRODUCT_EVENTS = "product-events"
    const val PRODUCT_EVENTS_DEAD_LETTER = "product-events.DLT"
    const val SIGNATURE_HEADER = "x-internal-signature"
    const val ORIGIN_PARTITION_HEADER = "x-original-partition"
    const val ORIGIN_OFFSET_HEADER = "x-original-offset"
    const val REASON_HEADER = "x-dead-letter-reason"
}
