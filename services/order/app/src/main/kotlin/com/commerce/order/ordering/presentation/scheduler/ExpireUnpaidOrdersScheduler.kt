package com.commerce.order.ordering.presentation.scheduler

import com.commerce.order.common.application.JobLock
import com.commerce.order.config.WorkerOnly
import com.commerce.order.ordering.application.ExpireUnpaidOrdersService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class ExpireUnpaidOrdersScheduler(
    private val expireUnpaidOrdersService: ExpireUnpaidOrdersService,
    private val jobLock: JobLock,
) {
    @Scheduled(fixedDelay = 10_000)
    fun run() {
        jobLock.runAlone(name = "order-job:expire") {
            do {
                val expired = expireUnpaidOrdersService()
            } while (expired > 0)
        }
    }
}
