package com.daon.commerce.notification.application.port

import com.daon.commerce.notification.application.dto.NotificationResult
import com.daon.commerce.notification.application.dto.PendingNotification
import com.daon.commerce.notification.domain.NotificationStatus
import com.daon.commerce.notification.domain.OrderEvent
import java.time.Instant

interface NotificationRepository {
    fun insert(
        event: OrderEvent,
        message: String,
        now: Instant,
    )

    fun claim(
        limit: Int,
        now: Instant,
        leaseUntil: Instant,
        token: String,
    ): List<PendingNotification>

    fun markSent(
        id: Long,
        token: String,
        now: Instant,
    ): Boolean

    fun markFailed(
        id: Long,
        token: String,
        status: NotificationStatus,
        nextAttemptAt: Instant,
        error: String,
    ): Boolean

    fun postpone(
        id: Long,
        token: String,
        nextAttemptAt: Instant,
    ): Boolean

    fun listByUser(userId: Long): List<NotificationResult>

    fun purgeFinished(
        before: Instant,
        limit: Int,
    ): Int
}
