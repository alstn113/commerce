package com.daon.commerce.order.product.presentation.scheduler

import com.daon.commerce.order.common.application.port.JobLockPort
import com.daon.commerce.order.config.WorkerOnly
import com.daon.commerce.order.product.application.PurgeProductEventsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class PurgeProductEventsScheduler(
    private val purgeProductEventsService: PurgeProductEventsService,
    private val jobLockPort: JobLockPort,
) {
    @Scheduled(fixedDelay = 3_600_000)
    fun run() {
        jobLockPort.runAlone(name = "order-job:purge-product-events") {
            do {
                val purged = purgeProductEventsService()
            } while (purged == PurgeProductEventsService.BATCH_SIZE)
        }
    }
}
