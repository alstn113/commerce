package com.commerce.notification.application

import com.commerce.notification.application.dto.NotificationResult
import com.commerce.notification.application.dto.UserNotificationsQuery
import org.springframework.stereotype.Service

@Service
class ListNotificationsService(private val notificationRepository: NotificationRepository) {
    operator fun invoke(query: UserNotificationsQuery): List<NotificationResult> {
        return notificationRepository.listByUser(query.userId)
    }
}
