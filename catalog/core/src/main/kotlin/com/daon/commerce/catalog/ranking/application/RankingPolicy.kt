package com.daon.commerce.catalog.ranking.application

import com.daon.commerce.catalog.ranking.domain.RankingWindow
import java.time.Duration

data class RankingPolicy(
    val window: RankingWindow,
    val futureTolerance: Duration,
    val candidates: Int,
    val snapshotSize: Int,
    val softTtl: Duration,
    val hardTtl: Duration,
    val refreshLockTtl: Duration,
    val refreshAttemptGap: Duration,
    val rebuildInterval: Duration,
    val rebuildLease: Duration,
    val rebuildPageOrders: Int,
    val rebuildAttempts: Int,
)
