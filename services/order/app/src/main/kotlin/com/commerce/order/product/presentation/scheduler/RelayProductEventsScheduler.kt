package com.commerce.order.product.presentation.scheduler

import com.commerce.order.config.WorkerOnly
import com.commerce.order.product.application.RelayProductEventsService
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
class RelayProductEventsScheduler(private val relayProductEventsService: RelayProductEventsService) {
    @Scheduled(fixedDelay = 500)
    fun run() {
        do {
            val relayed = relayProductEventsService()
        } while (relayed == RelayProductEventsService.BATCH_SIZE)
    }
}
