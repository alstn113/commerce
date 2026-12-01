package com.commerce.catalog.ranking.application

import com.commerce.catalog.ranking.domain.ApplyOutcome
import com.commerce.catalog.ranking.domain.RankedProduct
import com.commerce.catalog.ranking.domain.SaleDirection
import com.commerce.catalog.ranking.domain.SoldItem
import java.time.Instant

interface RankingBucketRepository {
    fun recordSale(
        eventId: String,
        bucket: Long,
        now: Instant,
        direction: SaleDirection,
        items: List<SoldItem>,
    ): ApplyOutcome

    fun topCandidates(buckets: List<Long>, limit: Int): List<RankedProduct>
}
