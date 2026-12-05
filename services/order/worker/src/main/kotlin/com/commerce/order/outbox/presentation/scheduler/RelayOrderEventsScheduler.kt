package com.commerce.order.outbox.presentation.scheduler

import com.commerce.order.outbox.application.OrderEventStored
import com.commerce.order.outbox.application.RelayOrderEventsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.TaskScheduler
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionalEventListener

@Component
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true", matchIfMissing = true)
class RelayOrderEventsScheduler(
    private val relayOrderEventsService: RelayOrderEventsService,
    taskScheduler: TaskScheduler,
) {
    private val relay = RelayTrigger(taskScheduler, ::drain)

    @Scheduled(fixedDelayString = "\${commerce.order-events-poll-delay:PT2S}")
    fun run() {
        relay.poll()
    }

    @TransactionalEventListener(OrderEventStored::class)
    fun wakeAfterCommit() {
        relay.wake()
    }

    private fun drain() {
        do {
            val relayed = relayOrderEventsService()
        } while (relayed == RelayOrderEventsService.BATCH_SIZE)
    }
}
