package com.daon.commerce.catalog.indexing.application

import java.time.Duration

data class IndexingPolicy(
    val scanPageSize: Int,
    val retainedOldIndexes: Int,
    val staleBuildingAfter: Duration,
)
