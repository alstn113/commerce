package com.commerce.order.product.presentation.scheduler

import com.commerce.order.outbox.presentation.scheduler.RelayTrigger
import com.commerce.order.product.application.ProductEventStored
import com.commerce.order.product.application.RelayProductEventsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.TaskScheduler
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionalEventListener

@Component
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true", matchIfMissing = true)
class RelayProductEventsScheduler(
    private val relayProductEventsService: RelayProductEventsService,
    taskScheduler: TaskScheduler,
) {
    private val relay = RelayTrigger(taskScheduler, ::drain)

    @Scheduled(fixedDelayString = "\${commerce.product-events-poll-delay:PT5S}")
    fun run() {
        relay.poll()
    }

    @TransactionalEventListener(ProductEventStored::class)
    fun wakeAfterCommit() {
        relay.wake()
    }

    private fun drain() {
        do {
            val relayed = relayProductEventsService()
        } while (relayed == RelayProductEventsService.BATCH_SIZE)
    }
}
