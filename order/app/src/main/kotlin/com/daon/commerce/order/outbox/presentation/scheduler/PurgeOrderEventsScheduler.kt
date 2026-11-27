package com.daon.commerce.order.outbox.presentation.scheduler

import com.daon.commerce.order.common.application.port.JobLockPort
import com.daon.commerce.order.config.WorkerOnly
import com.daon.commerce.order.outbox.application.PurgeOrderEventsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class PurgeOrderEventsScheduler(
    private val purgeOrderEventsService: PurgeOrderEventsService,
    private val jobLockPort: JobLockPort,
) {
    @Scheduled(fixedDelay = 3_600_000)
    fun run() {
        jobLockPort.runAlone(name = "order-job:purge") {
            do {
                val purged = purgeOrderEventsService()
            } while (purged == PurgeOrderEventsService.BATCH_SIZE)
        }
    }
}
