package com.daon.commerce.catalog.indexing.presentation.scheduler

import com.daon.commerce.catalog.config.WorkerOnly
import com.daon.commerce.catalog.indexing.application.ReindexProductsService
import com.daon.commerce.catalog.indexing.application.exception.ReindexAlreadyRunningException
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
    fun run() {
        try {
            reindexProductsService()
        } catch (exception: ReindexAlreadyRunningException) {
            log.info("scheduled reindex skipped: {}", exception.message)
        }
    }
}
