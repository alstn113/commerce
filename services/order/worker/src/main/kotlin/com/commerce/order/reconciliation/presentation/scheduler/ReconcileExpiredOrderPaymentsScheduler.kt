package com.commerce.order.reconciliation.presentation.scheduler

import com.commerce.order.reconciliation.application.ReconcileExpiredOrderPaymentsService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
class ReconcileExpiredOrderPaymentsScheduler(
    private val reconcileExpiredOrderPaymentsService: ReconcileExpiredOrderPaymentsService,
) {
    @Scheduled(fixedDelayString = "\${commerce.job-interval:PT10S}")
    @SchedulerLock(
        name = "order-job:reconcile-closed-payments",
        lockAtMostFor = "PT1M",
        lockAtLeastFor = "\${commerce.job-lock-at-least:PT5S}",
    )
    fun run() {
        reconcileExpiredOrderPaymentsService()
    }
}
