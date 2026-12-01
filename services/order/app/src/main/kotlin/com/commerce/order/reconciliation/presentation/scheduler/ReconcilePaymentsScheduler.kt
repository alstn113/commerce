package com.commerce.order.reconciliation.presentation.scheduler

import com.commerce.order.config.WorkerOnly
import com.commerce.order.reconciliation.application.ReconcilePaymentsService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
class ReconcilePaymentsScheduler(private val reconcilePaymentsService: ReconcilePaymentsService) {
    @Scheduled(fixedDelayString = "\${commerce.job-interval:PT10S}")
    @SchedulerLock(
        name = "order-job:reconcile",
        lockAtMostFor = "PT1M",
        lockAtLeastFor = "\${commerce.job-lock-at-least:PT5S}",
    )
    fun run() {
        repeat(MAX_ROUNDS) {
            if (reconcilePaymentsService() != ReconcilePaymentsService.BATCH_SIZE) {
                return
            }
        }
    }

    companion object {
        const val MAX_ROUNDS = 10
    }
}
