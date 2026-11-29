package com.daon.commerce.order.reconciliation.presentation.scheduler

import com.daon.commerce.order.common.application.JobLock
import com.daon.commerce.order.config.WorkerOnly
import com.daon.commerce.order.reconciliation.application.ReconcileTransactionsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class ReconcileTransactionsScheduler(
    private val reconcileTransactionsService: ReconcileTransactionsService,
    private val jobLock: JobLock,
) {
    @Scheduled(fixedDelay = 600_000)
    fun run() {
        jobLock.runAlone(name = "order-job:reconcile-transactions") {
            reconcileTransactionsService()
        }
    }
}
