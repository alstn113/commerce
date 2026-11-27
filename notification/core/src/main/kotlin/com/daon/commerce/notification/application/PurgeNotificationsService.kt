package com.daon.commerce.notification.application

import com.daon.commerce.notification.application.port.InboxRepository
import com.daon.commerce.notification.application.port.NotificationRepository
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

@Service
class PurgeNotificationsService(
    private val inboxRepository: InboxRepository,
    private val notificationRepository: NotificationRepository,
    private val clock: Clock,
) {
    operator fun invoke(): Int {
        val now = clock.instant()
        val purgedInbox = inboxRepository.purge(before = now.minus(INBOX_KEEP), limit = BATCH_SIZE)
        val purgedNotifications = notificationRepository.purgeFinished(
            before = now.minus(NOTIFICATION_KEEP),
            limit = BATCH_SIZE,
        )
        return purgedInbox + purgedNotifications
    }

    companion object {
        const val BATCH_SIZE = 1000
        val NOTIFICATION_KEEP: Duration = Duration.ofDays(90)
        val INBOX_KEEP: Duration = NOTIFICATION_KEEP
    }
}
