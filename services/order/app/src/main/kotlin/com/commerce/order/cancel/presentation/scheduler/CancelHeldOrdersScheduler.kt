package com.commerce.order.cancel.presentation.scheduler

import com.commerce.order.cancel.application.CancelHeldOrdersService
import com.commerce.order.config.WorkerOnly
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
class CancelHeldOrdersScheduler(private val cancelHeldOrdersService: CancelHeldOrdersService) {
    @Scheduled(fixedDelayString = "\${commerce.job-interval:PT10S}")
    @SchedulerLock(
        name = "order-job:hold",
        lockAtMostFor = "PT1M",
        lockAtLeastFor = "\${commerce.job-lock-at-least:PT5S}",
    )
    fun run() {
        cancelHeldOrdersService()
    }
}
