package com.daon.commerce.notification.application

import com.daon.commerce.notification.application.dto.NotificationResult
import com.daon.commerce.notification.application.dto.UserNotificationsQuery
import com.daon.commerce.notification.application.port.NotificationRepository
import org.springframework.stereotype.Service

@Service
class ListNotificationsService(private val notificationRepository: NotificationRepository) {
    operator fun invoke(query: UserNotificationsQuery): List<NotificationResult> {
        return notificationRepository.listByUser(query.userId)
    }
}
