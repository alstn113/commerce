package com.daon.commerce.order.cancel.presentation.scheduler

import com.daon.commerce.order.cancel.application.CancelHeldOrdersService
import com.daon.commerce.order.common.application.JobLock
import com.daon.commerce.order.config.WorkerOnly
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class CancelHeldOrdersScheduler(
    private val cancelHeldOrdersService: CancelHeldOrdersService,
    private val jobLock: JobLock,
) {
    @Scheduled(fixedDelay = 10_000)
    fun run() {
        jobLock.runAlone(name = "order-job:hold") {
            cancelHeldOrdersService()
        }
    }
}
