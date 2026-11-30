package com.commerce.coupon.usage.presentation.scheduler

import com.commerce.coupon.config.WorkerOnly
import com.commerce.coupon.usage.application.PurgeCommandLogsService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("coupon.jobs-enabled", havingValue = "true")
class UsageScheduler(private val purgeCommandLogsService: PurgeCommandLogsService) {
    @Scheduled(fixedDelay = 3_600_000)
    @SchedulerLock(name = "coupon-job:purge", lockAtMostFor = "PT30M", lockAtLeastFor = "PT5M")
    fun purge() {
        do {
            val purgedCount = purgeCommandLogsService()
        } while (purgedCount == PurgeCommandLogsService.BATCH_SIZE)
    }
}
