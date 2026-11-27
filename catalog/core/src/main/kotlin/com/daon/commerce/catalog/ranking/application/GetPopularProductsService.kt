package com.daon.commerce.catalog.ranking.application

import com.daon.commerce.catalog.ranking.application.dto.PopularProductsQuery
import com.daon.commerce.catalog.ranking.application.dto.PopularProductsResult
import com.daon.commerce.catalog.ranking.application.exception.PopularUnavailableException
import com.daon.commerce.catalog.ranking.application.port.PopularSnapshotPort
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

@Service
class GetPopularProductsService(
    private val popularSnapshotPort: PopularSnapshotPort,
    private val popularSnapshotRefreshHandler: PopularSnapshotRefreshHandler,
    private val rankingPolicy: RankingPolicy,
    private val clock: Clock,
) {
    operator fun invoke(query: PopularProductsQuery): PopularProductsResult {
        val now = clock.instant()
        val snapshot = popularSnapshotPort.current()
        if (snapshot == null || !snapshot.isFreshAt(now)) {
            popularSnapshotRefreshHandler.requestRefresh()
        }
        if (snapshot == null || !snapshot.isServableAt(now, rankingPolicy.hardTtl)) {
            throw PopularUnavailableException()
        }
        return PopularProductsResult(
            builtAt = snapshot.builtAt,
            stale = !snapshot.isFreshAt(now),
            servableFor = Duration.between(now, snapshot.servableUntil(rankingPolicy.hardTtl)),
            windowHours = rankingPolicy.window.totalDuration().toHours(),
            items = snapshot.items.take(query.limit),
        )
    }
}
