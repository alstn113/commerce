package com.daon.commerce.catalog.ranking.presentation.scheduler

import com.daon.commerce.catalog.config.WorkerOnly
import com.daon.commerce.catalog.ranking.application.RefreshPopularSnapshotService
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
