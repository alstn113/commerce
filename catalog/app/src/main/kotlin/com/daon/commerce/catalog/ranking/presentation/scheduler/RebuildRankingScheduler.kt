package com.daon.commerce.catalog.ranking.presentation.scheduler

import com.daon.commerce.catalog.config.WorkerOnly
import com.daon.commerce.catalog.ranking.application.RebuildRankingService
import com.daon.commerce.catalog.ranking.application.dto.RebuildRankingCommand
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class RebuildRankingScheduler(private val rebuildRankingService: RebuildRankingService) {
    @Scheduled(fixedDelayString = "\${catalog.ranking.rebuild-check-interval:30s}")
    fun run() {
        rebuildRankingService(RebuildRankingCommand(requireDue = true))
    }
}
