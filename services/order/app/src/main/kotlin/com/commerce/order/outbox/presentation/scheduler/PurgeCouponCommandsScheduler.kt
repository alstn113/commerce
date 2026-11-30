package com.commerce.order.outbox.presentation.scheduler

import com.commerce.order.config.WorkerOnly
import com.commerce.order.outbox.application.PurgeCouponCommandsService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class PurgeCouponCommandsScheduler(private val purgeCouponCommandsService: PurgeCouponCommandsService) {
    @Scheduled(fixedDelay = 3_600_000)
    @SchedulerLock(name = "order-job:purge-coupon-commands", lockAtMostFor = "PT30M", lockAtLeastFor = "PT5M")
    fun run() {
        do {
            val purged = purgeCouponCommandsService()
        } while (purged == PurgeCouponCommandsService.BATCH_SIZE)
    }
}
