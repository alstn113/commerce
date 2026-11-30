package com.commerce.order.checkout.presentation.scheduler

import com.commerce.order.checkout.application.PurgeExpiredCheckoutsService
import com.commerce.order.config.WorkerOnly
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class PurgeExpiredCheckoutsScheduler(private val purgeExpiredCheckoutsService: PurgeExpiredCheckoutsService) {
    @Scheduled(fixedDelay = 3_600_000)
    @SchedulerLock(name = "order-job:purge-checkouts", lockAtMostFor = "PT30M", lockAtLeastFor = "PT5M")
    fun run() {
        do {
            val purged = purgeExpiredCheckoutsService()
        } while (purged == PurgeExpiredCheckoutsService.BATCH_SIZE)
    }
}
