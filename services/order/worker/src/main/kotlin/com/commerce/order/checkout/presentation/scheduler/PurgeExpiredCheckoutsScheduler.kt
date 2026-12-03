package com.commerce.order.checkout.presentation.scheduler

import com.commerce.order.checkout.application.PurgeExpiredCheckoutsService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
class PurgeExpiredCheckoutsScheduler(private val purgeExpiredCheckoutsService: PurgeExpiredCheckoutsService) {
    @Scheduled(fixedDelay = 3_600_000)
    @SchedulerLock(name = "order-job:purge-checkouts", lockAtMostFor = "PT30M", lockAtLeastFor = "PT5M")
    fun run() {
        do {
            val purged = purgeExpiredCheckoutsService()
        } while (purged == PurgeExpiredCheckoutsService.BATCH_SIZE)
    }
}
