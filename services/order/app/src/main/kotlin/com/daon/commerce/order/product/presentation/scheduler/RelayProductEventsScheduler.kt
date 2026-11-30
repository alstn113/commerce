package com.daon.commerce.order.product.presentation.scheduler

import com.daon.commerce.order.config.WorkerOnly
import com.daon.commerce.order.product.application.RelayProductEventsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class RelayProductEventsScheduler(private val relayProductEventsService: RelayProductEventsService) {
    @Scheduled(fixedDelay = 500)
    fun run() {
        do {
            val relayed = relayProductEventsService()
        } while (relayed == RelayProductEventsService.BATCH_SIZE)
    }
}
