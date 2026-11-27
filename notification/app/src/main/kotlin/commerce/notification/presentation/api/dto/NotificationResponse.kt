package commerce.notification.presentation.api.dto

import commerce.notification.application.dto.NotificationView

data class NotificationResponse(val id: Long, val orderId: Long, val type: String, val message: String, val status: String) {
    companion object {
        fun from(view: NotificationView) = NotificationResponse(
            id = view.id,
            orderId = view.orderId,
            type = view.type,
            message = view.message,
            status = view.status,
        )
    }
}
