package com.commerce.notification.application

import com.commerce.notification.application.dto.NotificationResult
import com.commerce.notification.application.dto.PendingNotification
import com.commerce.notification.domain.NotificationStatus
import com.commerce.notification.domain.OrderEvent
import java.time.Instant

interface NotificationRepository {
    fun insertIfAbsent(event: OrderEvent, message: String, now: Instant)

    fun claim(
        limit: Int,
        now: Instant,
        leaseUntil: Instant,
        token: String,
    ): List<PendingNotification>

    fun startSending(id: Long, token: String, now: Instant): Boolean

    fun markProviderAccepted(
        id: Long,
        token: String,
        now: Instant,
        messageId: String,
    ): Boolean

    fun markFailed(
        id: Long,
        token: String,
        status: NotificationStatus,
        nextAttemptAt: Instant,
        error: String,
    ): Boolean

    fun postpone(id: Long, token: String, nextAttemptAt: Instant): Boolean

    fun listByUser(userId: Long): List<NotificationResult>

    fun purgeFinished(before: Instant, limit: Int): Int
}
