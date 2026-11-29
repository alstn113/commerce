package com.daon.commerce.order.outbox.application

import java.util.concurrent.CompletableFuture

interface EventPublisher {
    fun publish(key: String, value: String): CompletableFuture<*>
}
