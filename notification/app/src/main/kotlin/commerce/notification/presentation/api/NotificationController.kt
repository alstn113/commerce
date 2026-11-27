package commerce.notification.presentation.api

import commerce.notification.application.ListNotificationsService
import commerce.notification.presentation.api.dto.NotificationResponse
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController

@RestController
class NotificationController(private val list: ListNotificationsService) {
    @GetMapping("/users/{userId}/notifications")
    fun list(@PathVariable userId: Long) = list.invoke(userId).map { NotificationResponse.from(it) }
}
