package com.commerce.notification.presentation.api

import com.commerce.notification.application.ListNotificationsService
import com.commerce.notification.application.dto.UserNotificationsQuery
import com.commerce.notification.presentation.api.dto.NotificationResponse
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
class NotificationController(private val listNotificationsService: ListNotificationsService) {
    @GetMapping("/api/v1/users/me/notifications")
    fun list(@CurrentUserId userId: Long): ResponseEntity<List<NotificationResponse>> {
        val query = UserNotificationsQuery(userId)
        val results = listNotificationsService(query)
        val response = results.map { result -> NotificationResponse.from(result) }
        return ResponseEntity
            .ok()
            .body(response)
    }
}
