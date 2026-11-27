package com.daon.commerce.catalog.config

import com.daon.commerce.catalog.ranking.application.RankingPolicy
import com.daon.commerce.catalog.ranking.domain.RankingWindow
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class RankingConfig {
    @Bean
    fun rankingPolicy(rankingProperties: RankingProperties): RankingPolicy {
        return RankingPolicy(
            window = RankingWindow(
                bucketDuration = rankingProperties.bucketDuration,
                bucketCount = rankingProperties.windowBuckets,
            ),
            futureTolerance = rankingProperties.futureTolerance,
            candidates = rankingProperties.candidates,
            snapshotSize = rankingProperties.snapshotSize,
            softTtl = rankingProperties.softTtl,
            hardTtl = rankingProperties.hardTtl,
            refreshLockTtl = rankingProperties.refreshLockTtl,
            refreshAttemptGap = rankingProperties.refreshAttemptGap,
            rebuildInterval = rankingProperties.rebuildInterval,
            rebuildLease = rankingProperties.rebuildLease,
            rebuildPageOrders = rankingProperties.rebuildPageOrders,
            rebuildAttempts = rankingProperties.rebuildAttempts,
        )
    }
}
