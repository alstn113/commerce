package com.daon.commerce.catalog.ranking.application.port

import com.daon.commerce.catalog.ranking.domain.PublishOutcome
import com.daon.commerce.catalog.ranking.domain.SoldItem
import java.time.Instant

interface RankingRebuildRepository {
    fun readyAt(): Instant?

    fun begin(
        runId: String,
        lockToken: String,
    ): Boolean

    fun addPage(
        runId: String,
        bucket: Long,
        items: List<SoldItem>,
    ): Boolean

    fun publish(
        runId: String,
        lockToken: String,
        buckets: List<Long>,
        now: Instant,
    ): PublishOutcome

    fun discard(
        runId: String,
        buckets: List<Long>,
    )
}
