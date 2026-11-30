package com.commerce.catalog.ranking.presentation.scheduler

import com.commerce.catalog.config.WorkerOnly
import com.commerce.catalog.ranking.application.RefreshPopularSnapshotService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class RefreshPopularSnapshotScheduler(private val refreshPopularSnapshotService: RefreshPopularSnapshotService) {
    @Scheduled(fixedDelayString = "\${catalog.ranking.snapshot-interval:5s}")
    @SchedulerLock(
        name = "catalog-job:popular-snapshot",
        lockAtMostFor = "PT10S",
        lockAtLeastFor = "\${catalog.ranking.snapshot-lock-min:4s}",
    )
    fun run() {
        refreshPopularSnapshotService()
    }
}
