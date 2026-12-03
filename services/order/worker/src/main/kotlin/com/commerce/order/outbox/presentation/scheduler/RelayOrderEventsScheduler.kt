package com.commerce.order.outbox.presentation.scheduler

import com.commerce.order.outbox.application.RelayOrderEventsService
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
class RelayOrderEventsScheduler(private val relayOrderEventsService: RelayOrderEventsService) {
    @Scheduled(fixedDelay = 500)
    fun run() {
        do {
            val relayed = relayOrderEventsService()
        } while (relayed == RelayOrderEventsService.BATCH_SIZE)
    }
}
