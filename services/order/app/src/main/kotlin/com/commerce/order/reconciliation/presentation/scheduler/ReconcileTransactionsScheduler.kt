package com.commerce.order.reconciliation.presentation.scheduler

import com.commerce.order.config.WorkerOnly
import com.commerce.order.reconciliation.application.ReconcileTransactionsService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
class ReconcileTransactionsScheduler(private val reconcileTransactionsService: ReconcileTransactionsService) {
    @Scheduled(fixedDelay = 600_000)
    @SchedulerLock(name = "order-job:reconcile-transactions", lockAtMostFor = "PT10M", lockAtLeastFor = "PT1M")
    fun run() {
        reconcileTransactionsService()
    }
}
