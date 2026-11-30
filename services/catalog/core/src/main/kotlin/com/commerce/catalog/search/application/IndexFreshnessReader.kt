package com.commerce.catalog.search.application

import java.time.Instant

interface IndexFreshnessReader {
    fun lastIndexedOccurredAt(): Instant?
}
