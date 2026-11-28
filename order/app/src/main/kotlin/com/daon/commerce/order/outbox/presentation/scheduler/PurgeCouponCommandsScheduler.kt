package com.daon.commerce.order.outbox.presentation.scheduler

import com.daon.commerce.order.common.application.port.JobLockPort
import com.daon.commerce.order.config.WorkerOnly
import com.daon.commerce.order.outbox.application.PurgeCouponCommandsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class PurgeCouponCommandsScheduler(
    private val purgeCouponCommandsService: PurgeCouponCommandsService,
    private val jobLockPort: JobLockPort,
) {
    @Scheduled(fixedDelay = 3_600_000)
    fun run() {
        jobLockPort.runAlone(name = "order-job:purge-coupon-commands") {
            do {
                val purged = purgeCouponCommandsService()
            } while (purged == PurgeCouponCommandsService.BATCH_SIZE)
        }
    }
}
