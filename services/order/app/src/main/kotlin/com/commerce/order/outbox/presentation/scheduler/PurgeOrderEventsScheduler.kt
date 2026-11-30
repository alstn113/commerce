package com.commerce.order.outbox.presentation.scheduler

import com.commerce.order.config.WorkerOnly
import com.commerce.order.outbox.application.PurgeOrderEventsService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class PurgeOrderEventsScheduler(private val purgeOrderEventsService: PurgeOrderEventsService) {
    @Scheduled(fixedDelay = 3_600_000)
    @SchedulerLock(name = "order-job:purge", lockAtMostFor = "PT30M", lockAtLeastFor = "PT5M")
    fun run() {
        do {
            val purged = purgeOrderEventsService()
        } while (purged == PurgeOrderEventsService.BATCH_SIZE)
    }
}
