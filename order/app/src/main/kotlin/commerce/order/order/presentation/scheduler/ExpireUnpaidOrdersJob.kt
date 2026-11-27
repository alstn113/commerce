package commerce.order.order.presentation.scheduler

import commerce.order.common.application.port.JobLockPort
import commerce.order.config.WorkerOnly
import commerce.order.order.application.ExpireUnpaidOrdersService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class ExpireUnpaidOrdersJob(
    private val expireUnpaidOrdersService: ExpireUnpaidOrdersService,
    private val jobLockPort: JobLockPort,
) {
    @Scheduled(fixedDelay = 10_000)
    fun run() {
        jobLockPort.runAlone(name = "order-job:expire") {
            do {
                val expired = expireUnpaidOrdersService()
            } while (expired > 0)
        }
    }
}
