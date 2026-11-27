package commerce.notification.application

import commerce.notification.application.port.NotificationRepository
import org.springframework.stereotype.Service

@Service
class ListNotificationsService(private val notifications: NotificationRepository) {
    operator fun invoke(userId: Long) = notifications.listByUser(userId)
}
