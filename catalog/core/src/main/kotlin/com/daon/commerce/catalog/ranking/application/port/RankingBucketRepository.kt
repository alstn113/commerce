package com.daon.commerce.catalog.ranking.application.port

import com.daon.commerce.catalog.ranking.domain.ApplyOutcome
import com.daon.commerce.catalog.ranking.domain.RankedProduct
import com.daon.commerce.catalog.ranking.domain.SaleDirection
import com.daon.commerce.catalog.ranking.domain.SoldItem
import java.time.Instant

interface RankingBucketRepository {
    fun apply(
        eventId: String,
        bucket: Long,
        now: Instant,
        direction: SaleDirection,
        items: List<SoldItem>,
    ): ApplyOutcome

    fun topCandidates(
        buckets: List<Long>,
        limit: Int,
    ): List<RankedProduct>
}
