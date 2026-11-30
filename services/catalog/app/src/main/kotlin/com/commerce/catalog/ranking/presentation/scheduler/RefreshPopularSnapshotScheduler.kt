package com.commerce.catalog.ranking.presentation.scheduler

import com.commerce.catalog.config.WorkerOnly
import com.commerce.catalog.ranking.application.RefreshPopularSnapshotService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class RefreshPopularSnapshotScheduler(private val refreshPopularSnapshotService: RefreshPopularSnapshotService) {
    @Scheduled(fixedDelayString = "\${catalog.ranking.snapshot-interval:5s}")
    fun run() {
        refreshPopularSnapshotService()
    }
}
