package com.daon.commerce.order.reconciliation.presentation.scheduler

import com.daon.commerce.order.common.application.port.JobLockPort
import com.daon.commerce.order.config.WorkerOnly
import com.daon.commerce.order.reconciliation.application.ReconcilePaymentsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class ReconcilePaymentsScheduler(
    private val reconcilePaymentsService: ReconcilePaymentsService,
    private val jobLockPort: JobLockPort,
) {
    @Scheduled(fixedDelay = 10_000)
    fun run() {
        jobLockPort.runAlone(name = "order-job:reconcile") {
            repeat(MAX_ROUNDS) {
                if (reconcilePaymentsService() != ReconcilePaymentsService.BATCH_SIZE) {
                    return@runAlone
                }
            }
        }
    }

    companion object {
        const val MAX_ROUNDS = 10
    }
}
