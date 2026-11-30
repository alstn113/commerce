package com.commerce.order.reconciliation.presentation.scheduler

import com.commerce.order.config.WorkerOnly
import com.commerce.order.reconciliation.application.ReconcilePaymentsService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class ReconcilePaymentsScheduler(private val reconcilePaymentsService: ReconcilePaymentsService) {
    @Scheduled(fixedDelay = 10_000)
    @SchedulerLock(name = "order-job:reconcile", lockAtMostFor = "PT10M", lockAtLeastFor = "PT5S")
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
