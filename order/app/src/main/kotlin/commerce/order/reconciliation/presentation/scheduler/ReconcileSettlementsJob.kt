package commerce.order.reconciliation.presentation.scheduler

import commerce.order.common.application.port.JobLockPort
import commerce.order.config.WorkerOnly
import commerce.order.reconciliation.application.ReconcileSettlementsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class ReconcileSettlementsJob(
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
