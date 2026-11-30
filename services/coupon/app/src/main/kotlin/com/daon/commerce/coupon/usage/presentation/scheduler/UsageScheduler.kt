package com.daon.commerce.coupon.usage.presentation.scheduler

import com.daon.commerce.coupon.config.WorkerOnly
import com.daon.commerce.coupon.usage.application.PurgeCommandLogsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@EnableScheduling
@ConditionalOnProperty("coupon.jobs-enabled", havingValue = "true")
class UsageScheduler(private val purgeCommandLogsService: PurgeCommandLogsService) {
    @Scheduled(fixedDelay = 3_600_000)
    fun purge() {
        do {
            val purgedCount = purgeCommandLogsService()
        } while (purgedCount == PurgeCommandLogsService.BATCH_SIZE)
    }
}
