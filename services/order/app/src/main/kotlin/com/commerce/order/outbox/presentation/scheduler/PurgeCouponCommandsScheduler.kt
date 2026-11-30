package com.commerce.order.outbox.presentation.scheduler

import com.commerce.order.common.application.JobLock
import com.commerce.order.config.WorkerOnly
import com.commerce.order.outbox.application.PurgeCouponCommandsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class PurgeCouponCommandsScheduler(
    private val purgeCouponCommandsService: PurgeCouponCommandsService,
    private val jobLock: JobLock,
) {
    @Scheduled(fixedDelay = 3_600_000)
    fun run() {
        jobLock.runAlone(name = "order-job:purge-coupon-commands") {
            do {
                val purged = purgeCouponCommandsService()
            } while (purged == PurgeCouponCommandsService.BATCH_SIZE)
        }
    }
}
