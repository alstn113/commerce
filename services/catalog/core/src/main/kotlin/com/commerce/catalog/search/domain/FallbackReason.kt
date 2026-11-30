package com.commerce.catalog.search.domain

enum class FallbackReason {
    TIMEOUT,
    ERROR,
    CIRCUIT_OPEN,
    INDEX_MISSING,
    CONTINUATION,
}
