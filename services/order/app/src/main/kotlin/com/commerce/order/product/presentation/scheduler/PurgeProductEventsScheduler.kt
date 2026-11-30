package com.commerce.order.product.presentation.scheduler

import com.commerce.order.config.WorkerOnly
import com.commerce.order.product.application.PurgeProductEventsService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class PurgeProductEventsScheduler(private val purgeProductEventsService: PurgeProductEventsService) {
    @Scheduled(fixedDelay = 3_600_000)
    @SchedulerLock(name = "order-job:purge-product-events", lockAtMostFor = "PT30M", lockAtLeastFor = "PT5M")
    fun run() {
        do {
            val purged = purgeProductEventsService()
        } while (purged == PurgeProductEventsService.BATCH_SIZE)
    }
}
