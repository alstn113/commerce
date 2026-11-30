package com.commerce.order.cancel.presentation.scheduler

import com.commerce.order.cancel.application.CancelHeldOrdersService
import com.commerce.order.config.WorkerOnly
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class CancelHeldOrdersScheduler(private val cancelHeldOrdersService: CancelHeldOrdersService) {
    @Scheduled(fixedDelay = 10_000)
    @SchedulerLock(name = "order-job:hold", lockAtMostFor = "PT10M", lockAtLeastFor = "PT5S")
    fun run() {
        cancelHeldOrdersService()
    }
}
