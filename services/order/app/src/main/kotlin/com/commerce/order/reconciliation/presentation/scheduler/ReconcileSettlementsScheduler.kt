package com.commerce.order.reconciliation.presentation.scheduler

import com.commerce.order.config.WorkerOnly
import com.commerce.order.reconciliation.application.ReconcileSettlementsService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
class ReconcileSettlementsScheduler(private val reconcileSettlementsService: ReconcileSettlementsService) {
    @Scheduled(cron = "0 0 7 * * *", zone = "Asia/Seoul")
    @SchedulerLock(name = "order-job:reconcile-settlements", lockAtMostFor = "PT1H", lockAtLeastFor = "PT10M")
    fun run() {
        reconcileSettlementsService()
    }
}
