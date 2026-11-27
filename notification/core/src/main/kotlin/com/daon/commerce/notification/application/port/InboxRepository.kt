package com.daon.commerce.notification.application.port

import com.daon.commerce.notification.domain.OrderEvent
import java.time.Instant

interface InboxRepository {
    fun add(
        event: OrderEvent,
        receivedAt: Instant,
    ): Boolean

    fun purge(
        before: Instant,
        limit: Int,
    ): Int
}
