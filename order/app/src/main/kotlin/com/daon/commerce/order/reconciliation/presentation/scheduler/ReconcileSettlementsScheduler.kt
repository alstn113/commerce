package com.daon.commerce.order.reconciliation.presentation.scheduler

import com.daon.commerce.order.common.application.port.JobLockPort
import com.daon.commerce.order.config.WorkerOnly
import com.daon.commerce.order.reconciliation.application.ReconcileSettlementsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class ReconcileSettlementsScheduler(
    private val reconcileSettlementsService: ReconcileSettlementsService,
    private val jobLockPort: JobLockPort,
) {
    @Scheduled(cron = "0 0 7 * * *", zone = "Asia/Seoul")
    fun run() {
        jobLockPort.runAlone(name = "order-job:reconcile-settlements") {
            reconcileSettlementsService()
        }
    }
}
