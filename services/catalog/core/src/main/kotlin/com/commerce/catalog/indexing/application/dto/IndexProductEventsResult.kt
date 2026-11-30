package com.commerce.catalog.indexing.application.dto

data class IndexProductEventsResult(
    val received: Int,
    val coalesced: Int,
    val indexed: Int,
    val stale: Int,
    val deadLettered: Int,
)
