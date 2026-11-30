package com.commerce.catalog.indexing.presentation.scheduler

import com.commerce.catalog.common.application.exception.BaseException
import com.commerce.catalog.config.WorkerOnly
import com.commerce.catalog.indexing.application.BootstrapReindexService
import com.commerce.catalog.indexing.application.exception.ReindexAlreadyRunningException
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty(
    name = ["commerce.jobs-enabled", "catalog.indexing.bootstrap-reindex"],
    havingValue = "true",
    matchIfMissing = true,
)
class BootstrapReindexScheduler(private val bootstrapReindexService: BootstrapReindexService) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(
        fixedDelayString = "\${catalog.indexing.bootstrap-reindex-interval:30s}",
        initialDelayString = "\${catalog.indexing.bootstrap-reindex-initial-delay:5s}",
    )
    @SchedulerLock(
        name = ReindexProductsScheduler.REINDEX_LOCK_NAME,
        lockAtMostFor = "\${catalog.indexing.stale-building-after:1h}",
    )
    fun run() {
        try {
            bootstrapReindexService()?.let { result ->
                log.info("bootstrap reindex built {} with {} products", result.indexName, result.scanned)
            }
        } catch (exception: ReindexAlreadyRunningException) {
            log.info("bootstrap reindex skipped: {}", exception.message)
        } catch (exception: BaseException) {
            log.warn("bootstrap reindex failed and is retried: {}", exception.message)
        }
    }
}
