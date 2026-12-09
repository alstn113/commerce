package com.commerce.notification.application

import org.springframework.stereotype.Service
import java.time.Clock

@Service
class PurgeNotificationsService(
    private val inboxRepository: InboxRepository,
    private val notificationRepository: NotificationRepository,
    private val clock: Clock,
) {
    operator fun invoke(): Int {
        val cutoff = clock.instant().minus(NOTIFICATION_RETENTION)
        val purgedInbox = inboxRepository.purge(before = cutoff, limit = BATCH_SIZE)
        val purgedNotifications = notificationRepository.purgeFinished(before = cutoff, limit = BATCH_SIZE)
        return purgedInbox + purgedNotifications
    }

    companion object {
        const val BATCH_SIZE = 1000
    }
}
