package com.commerce.order.reconciliation.presentation.scheduler

import com.commerce.order.common.application.JobLock
import com.commerce.order.config.WorkerOnly
import com.commerce.order.reconciliation.application.ReconcileSettlementsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class ReconcileSettlementsScheduler(
    private val reconcileSettlementsService: ReconcileSettlementsService,
    private val jobLock: JobLock,
) {
    @Scheduled(cron = "0 0 7 * * *", zone = "Asia/Seoul")
    fun run() {
        jobLock.runAlone(name = "order-job:reconcile-settlements") {
            reconcileSettlementsService()
        }
    }
}
