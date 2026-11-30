package com.commerce.catalog.indexing.presentation.scheduler

import com.commerce.catalog.config.WorkerOnly
import com.commerce.catalog.indexing.application.ReindexProductsService
import com.commerce.catalog.indexing.application.exception.ReindexAlreadyRunningException
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty(
    name = ["commerce.jobs-enabled", "catalog.indexing.scheduled-reindex-enabled"],
    havingValue = "true",
)
class ReindexProductsScheduler(private val reindexProductsService: ReindexProductsService) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(
        fixedDelayString = "\${catalog.indexing.scheduled-reindex-interval:24h}",
        initialDelayString = "\${catalog.indexing.scheduled-reindex-initial-delay:1m}",
    )
    @SchedulerLock(
        name = REINDEX_LOCK_NAME,
        lockAtMostFor = "\${catalog.indexing.stale-building-after:1h}",
    )
    fun run() {
        try {
            reindexProductsService()
        } catch (exception: ReindexAlreadyRunningException) {
            log.info("scheduled reindex skipped: {}", exception.message)
        }
    }

    companion object {
        const val REINDEX_LOCK_NAME = "catalog-job:reindex"
    }
}
