package commerce.order.cancel.presentation.scheduler

import commerce.order.cancel.application.CancelHeldOrdersService
import commerce.order.common.application.port.JobLockPort
import commerce.order.config.WorkerOnly
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class CancelHeldOrdersJob(
    private val cancelHeldOrdersService: CancelHeldOrdersService,
    private val jobLockPort: JobLockPort,
) {
    @Scheduled(fixedDelay = 10_000)
    fun run() {
        jobLockPort.runAlone(name = "order-job:hold") {
            cancelHeldOrdersService()
        }
    }
}
