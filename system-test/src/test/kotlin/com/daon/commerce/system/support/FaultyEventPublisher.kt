package com.daon.commerce.system.support

import com.daon.commerce.order.outbox.application.port.EventPublishPort
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicInteger

class FaultyEventPublisher(private val eventPublishPort: EventPublishPort) : EventPublishPort {
    val failNext = AtomicInteger()
    val neverAcknowledgeNext = AtomicInteger()

    override fun publish(key: String, value: String): CompletableFuture<*> {
        if (failNext.getAndUpdate { remaining -> maxOf(0, remaining - 1) } > 0) {
            return CompletableFuture.failedFuture<Unit>(IllegalStateException("broker unavailable"))
        }
        if (neverAcknowledgeNext.getAndUpdate { remaining -> maxOf(0, remaining - 1) } > 0) {
            return CompletableFuture<Unit>()
        }
        return eventPublishPort.publish(key, value)
    }
}
