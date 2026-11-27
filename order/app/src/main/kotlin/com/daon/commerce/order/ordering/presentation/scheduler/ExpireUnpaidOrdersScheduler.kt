package com.daon.commerce.order.ordering.presentation.scheduler

import com.daon.commerce.order.common.application.port.JobLockPort
import com.daon.commerce.order.config.WorkerOnly
import com.daon.commerce.order.ordering.application.ExpireUnpaidOrdersService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class ExpireUnpaidOrdersScheduler(
    private val expireUnpaidOrdersService: ExpireUnpaidOrdersService,
    private val jobLockPort: JobLockPort,
) {
    @Scheduled(fixedDelay = 10_000)
    fun run() {
        jobLockPort.runAlone(name = "order-job:expire") {
            do {
                val expired = expireUnpaidOrdersService()
            } while (expired > 0)
        }
    }
}
