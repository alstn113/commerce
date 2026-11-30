package com.commerce.order.ordering.presentation.scheduler

import com.commerce.order.config.WorkerOnly
import com.commerce.order.ordering.application.ExpireUnpaidOrdersService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class ExpireUnpaidOrdersScheduler(private val expireUnpaidOrdersService: ExpireUnpaidOrdersService) {
    @Scheduled(fixedDelay = 10_000)
    @SchedulerLock(name = "order-job:expire", lockAtMostFor = "PT10M", lockAtLeastFor = "PT5S")
    fun run() {
        do {
            val expired = expireUnpaidOrdersService()
        } while (expired > 0)
    }
}
