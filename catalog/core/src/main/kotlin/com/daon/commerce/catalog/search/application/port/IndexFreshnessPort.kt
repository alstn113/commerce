package com.daon.commerce.catalog.search.application.port

import java.time.Instant

interface IndexFreshnessPort {
    fun lastIndexedOccurredAt(): Instant?
}
