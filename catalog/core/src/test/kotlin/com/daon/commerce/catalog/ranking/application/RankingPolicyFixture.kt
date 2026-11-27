package com.daon.commerce.catalog.ranking.application

import com.daon.commerce.catalog.ranking.domain.RankingWindow
import java.time.Duration

object RankingPolicyFixture {
    fun standard(
        candidates: Int = 200,
        snapshotSize: Int = 100,
        rebuildAttempts: Int = 3,
    ): RankingPolicy {
        return RankingPolicy(
            window = RankingWindow(bucketDuration = Duration.ofHours(1), bucketCount = 24),
            futureTolerance = Duration.ofMinutes(5),
            candidates = candidates,
            snapshotSize = snapshotSize,
            softTtl = Duration.ofSeconds(10),
            hardTtl = Duration.ofSeconds(60),
            refreshLockTtl = Duration.ofSeconds(15),
            refreshAttemptGap = Duration.ofSeconds(1),
            rebuildInterval = Duration.ofHours(1),
            rebuildLease = Duration.ofMinutes(30),
            rebuildPageOrders = 2_000,
            rebuildAttempts = rebuildAttempts,
        )
    }
}
