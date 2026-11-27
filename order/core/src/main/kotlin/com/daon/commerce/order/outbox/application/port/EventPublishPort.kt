package com.daon.commerce.order.outbox.application.port

import java.util.concurrent.CompletableFuture

interface EventPublishPort {
    fun publish(
        key: String,
        value: String,
    ): CompletableFuture<*>
}
