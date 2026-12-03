package com.commerce.catalog.ranking.presentation.scheduler

import com.commerce.catalog.ranking.application.RebuildRankingService
import com.commerce.catalog.ranking.application.dto.RebuildRankingCommand
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
class RebuildRankingScheduler(private val rebuildRankingService: RebuildRankingService) {
    @Scheduled(fixedDelayString = "\${catalog.ranking.rebuild-check-interval:30s}")
    fun run() {
        rebuildRankingService(RebuildRankingCommand(requireDue = true))
    }
}
