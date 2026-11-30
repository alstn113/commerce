package com.commerce.notification.application

import com.commerce.notification.domain.OrderEvent
import java.time.Instant

interface InboxRepository {
    fun add(event: OrderEvent, receivedAt: Instant): Boolean

    fun purge(before: Instant, limit: Int): Int
}
