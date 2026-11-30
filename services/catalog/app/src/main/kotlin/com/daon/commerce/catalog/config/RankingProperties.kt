package com.daon.commerce.catalog.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("catalog.ranking")
data class RankingProperties(
    val bucketDuration: Duration = Duration.ofHours(1),
    val windowBuckets: Int = 24,
    val futureTolerance: Duration = Duration.ofMinutes(5),
    val candidates: Int = 200,
    val snapshotSize: Int = 100,
    val softTtl: Duration = Duration.ofSeconds(10),
    val hardTtl: Duration = Duration.ofSeconds(60),
    val refreshLockTtl: Duration = Duration.ofSeconds(15),
    val refreshAttemptGap: Duration = Duration.ofSeconds(1),
    val rebuildInterval: Duration = Duration.ofHours(1),
    val rebuildLease: Duration = Duration.ofMinutes(30),
    val rebuildPageOrders: Int = 2_000,
    val rebuildAttempts: Int = 3,
) {
    init {
        require(bucketDuration.toMillis() > 0) { "catalog.ranking.bucket-duration은 0보다 커야 합니다" }
        require(windowBuckets >= 1) { "catalog.ranking.window-buckets는 1 이상이어야 합니다" }
        require(!futureTolerance.isNegative) { "catalog.ranking.future-tolerance는 음수일 수 없습니다" }
        require(snapshotSize in 1..candidates) { "catalog.ranking.snapshot-size는 1 이상 candidates 이하여야 합니다" }
        require(softTtl.isPositive && softTtl < hardTtl) { "catalog.ranking.soft-ttl은 0보다 크고 hard-ttl보다 짧아야 합니다" }
        require(refreshLockTtl.isPositive) { "catalog.ranking.refresh-lock-ttl은 0보다 커야 합니다" }
        require(!refreshAttemptGap.isNegative) { "catalog.ranking.refresh-attempt-gap은 음수일 수 없습니다" }
        require(rebuildInterval.isPositive && rebuildLease.isPositive) {
            "catalog.ranking.rebuild-interval과 rebuild-lease는 0보다 커야 합니다"
        }
        require(rebuildPageOrders in 1..MAX_PAGE_ORDERS) {
            "catalog.ranking.rebuild-page-orders는 1 이상 $MAX_PAGE_ORDERS 이하여야 합니다"
        }
        require(rebuildAttempts >= 1) { "catalog.ranking.rebuild-attempts는 1 이상이어야 합니다" }
    }

    companion object {
        const val MAX_PAGE_ORDERS = 5_000
    }
}
