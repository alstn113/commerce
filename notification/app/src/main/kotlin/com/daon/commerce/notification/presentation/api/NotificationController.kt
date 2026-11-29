package com.daon.commerce.notification.presentation.api

import com.daon.commerce.notification.application.ListNotificationsService
import com.daon.commerce.notification.application.dto.UserNotificationsQuery
import com.daon.commerce.notification.presentation.api.dto.NotificationResponse
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
class NotificationController(private val listNotificationsService: ListNotificationsService) {
    @GetMapping("/users/me/notifications")
    fun list(@CurrentUserId userId: Long): List<NotificationResponse> {
        val query = UserNotificationsQuery(userId)
        val results = listNotificationsService(query)
        return results.map { result -> NotificationResponse.from(result) }
    }
}
