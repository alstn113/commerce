package com.commerce.catalog.indexing.infra.kafka.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("catalog.indexing")
data class IndexingProperties(
    val consumerGroup: String = "catalog-indexer",
    val scanPageSize: Int = 1_000,
    val retainedOldIndexes: Int = 1,
    val staleBuildingAfter: Duration = Duration.ofHours(1),
    val reindexTargetCacheTtl: Duration = Duration.ofSeconds(1),
    val bootstrapReindex: Boolean = true,
    val scheduledReindexEnabled: Boolean = false,
    val scheduledReindexInterval: Duration = Duration.ofHours(24),
    val scheduledReindexInitialDelay: Duration = Duration.ofMinutes(1),
) {
    init {
        require(consumerGroup.isNotBlank()) { "catalog.indexing.consumer-group을 설정해야 합니다" }
        require(scanPageSize in 1..MAX_SCAN_PAGE_SIZE) {
            "catalog.indexing.scan-page-size는 1 이상 $MAX_SCAN_PAGE_SIZE 이하여야 합니다"
        }
        require(retainedOldIndexes >= 0) { "catalog.indexing.retained-old-indexes는 음수일 수 없습니다" }
        require(staleBuildingAfter.isPositive) { "catalog.indexing.stale-building-after는 0보다 커야 합니다" }
        require(reindexTargetCacheTtl.isPositive) { "catalog.indexing.reindex-target-cache-ttl은 0보다 커야 합니다" }
        require(scheduledReindexInterval.isPositive) {
            "catalog.indexing.scheduled-reindex-interval은 0보다 커야 합니다"
        }
    }

    companion object {
        const val MAX_SCAN_PAGE_SIZE = 2_000
    }
}
