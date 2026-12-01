package com.commerce.order

import com.commerce.order.outbox.application.EventPublisher
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicInteger

class FaultyEventPublisher(private val eventPublisher: EventPublisher) : EventPublisher {
    val failNext = AtomicInteger()

    fun reset() {
        failNext.set(0)
    }

    override fun publish(key: String, value: String): CompletableFuture<*> {
        if (failNext.getAndUpdate { remaining -> maxOf(0, remaining - 1) } > 0) {
            return CompletableFuture.failedFuture<Unit>(IllegalStateException("broker unavailable"))
        }
        return eventPublisher.publish(key, value)
    }
}
