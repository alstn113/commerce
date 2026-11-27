package commerce.notification.application.dto

data class NotificationView(val id: Long, val orderId: Long, val type: String, val message: String, val status: String)
