package commerce.order.outbox.presentation.scheduler

import commerce.order.config.WorkerOnly
import commerce.order.outbox.application.RelayOrderEventsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class RelayOrderEventsJob(private val relayOrderEventsService: RelayOrderEventsService) {
    @Scheduled(fixedDelay = 500)
    fun run() {
        do {
            val relayed = relayOrderEventsService()
        } while (relayed == RelayOrderEventsService.BATCH_SIZE)
    }
}
