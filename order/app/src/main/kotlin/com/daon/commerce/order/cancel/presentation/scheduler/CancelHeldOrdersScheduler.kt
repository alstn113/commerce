package com.daon.commerce.order.cancel.presentation.scheduler

import com.daon.commerce.order.cancel.application.CancelHeldOrdersService
import com.daon.commerce.order.common.application.port.JobLockPort
import com.daon.commerce.order.config.WorkerOnly
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class CancelHeldOrdersScheduler(
    private val cancelHeldOrdersService: CancelHeldOrdersService,
    private val jobLockPort: JobLockPort,
) {
    @Scheduled(fixedDelay = 10_000)
    fun run() {
        jobLockPort.runAlone(name = "order-job:hold") {
            cancelHeldOrdersService()
        }
    }
}
