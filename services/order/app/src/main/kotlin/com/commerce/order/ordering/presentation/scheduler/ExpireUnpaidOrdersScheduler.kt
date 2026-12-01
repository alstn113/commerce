package com.commerce.order.ordering.presentation.scheduler

import com.commerce.order.config.WorkerOnly
import com.commerce.order.ordering.application.ExpireUnpaidOrdersService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
class ExpireUnpaidOrdersScheduler(private val expireUnpaidOrdersService: ExpireUnpaidOrdersService) {
    @Scheduled(fixedDelayString = "\${commerce.job-interval:PT10S}")
    @SchedulerLock(
        name = "order-job:expire",
        lockAtMostFor = "PT1M",
        lockAtLeastFor = "\${commerce.job-lock-at-least:PT5S}",
    )
    fun run() {
        do {
            val expired = expireUnpaidOrdersService()
        } while (expired > 0)
    }
}
